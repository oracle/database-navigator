/*
 * Copyright 2026 Oracle and/or its affiliates
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.dbn.assistant.mcp;

import com.dbn.assistant.mcp.model.AssistantMcpToolInfo;
import com.dbn.assistant.mcp.model.AssistantMcpServer;
import com.dbn.assistant.tool.approval.AssistantToolApprovalStatus;
import com.dbn.common.EntityId;
import com.dbn.common.sign.Signed;
import com.dbn.common.state.PersistentStateElement;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;


import static com.dbn.assistant.tool.approval.AssistantToolApprovalStatus.APPROVED;
import static com.dbn.assistant.tool.approval.AssistantToolApprovalStatus.BLOCKED;
import static com.dbn.assistant.tool.approval.AssistantToolApprovalStatus.PROMPTED;
import static com.dbn.common.options.setting.Settings.childrenOf;
import static com.dbn.common.options.setting.Settings.constantAttribute;
import static com.dbn.common.options.setting.Settings.enumAttribute;
import static com.dbn.common.options.setting.Settings.newElement;
import static com.dbn.common.options.setting.Settings.setConstantAttribute;
import static com.dbn.common.options.setting.Settings.setEnumAttribute;
import static com.dbn.common.options.setting.Settings.setStringAttribute;
import static com.dbn.common.options.setting.Settings.stringAttribute;

public class AssistantMcpToolApprovals implements PersistentStateElement, Signed {
    private final Map<EntityId, AssistantToolApprovalStatus> servers = new ConcurrentHashMap<>();
    private final Map<EntityId, Map<String, ToolApproval>> tools = new ConcurrentHashMap<>();

    private final Map<EntityId, String> fingerprints = new ConcurrentHashMap<>();
    private final Function<EntityId, AssistantMcpServer> serverResolver;

    public AssistantMcpToolApprovals(Function<EntityId, AssistantMcpServer> serverResolver) {
        this.serverResolver = serverResolver;
    }

    private boolean validateIdentity(EntityId id) {
        if (id == null) return false;

        AssistantMcpServer server = serverResolver.apply(id);
        if (server == null) return false;

        String fingerprint = server.getEndpointFingerprint();
        String previous = fingerprints.put(id, fingerprint);
        if (previous != null && !previous.equals(fingerprint)) {
            servers.remove(id);
            tools.remove(id);
            updateSignature();
        }
        return true;
    }

    private final AtomicInteger signature = new AtomicInteger(0);


    private void updateSignature() {
        signature.incrementAndGet();
    }

    public int getSignature() {
        return signature.get();
    }

    public void setStatus(EntityId serverId, AssistantMcpToolInfo toolInfo, AssistantToolApprovalStatus status) {
        if (!validateIdentity(serverId)) return;

        Map<String, ToolApproval> approvals = tools.computeIfAbsent(serverId, k -> new ConcurrentHashMap<>());
        approvals.put(toolInfo.getName(), new ToolApproval(status, toolInfo.getSignature()));
        updateSignature();
    }

    public void setStatus(EntityId serverId, AssistantToolApprovalStatus status) {
        if (!validateIdentity(serverId)) return;

        servers.put(serverId, status);
        tools.remove(serverId);
        updateSignature();
    }

    public void setStatus(EntityId serverId, List<AssistantMcpToolInfo> toolInfos, AssistantToolApprovalStatus status) {
        if (!validateIdentity(serverId)) return;

        if (status == APPROVED) {
            servers.put(serverId, status);
        } else {
            servers.remove(serverId);
        }

        Map<String, ToolApproval> approvals = tools.computeIfAbsent(serverId, k -> new ConcurrentHashMap<>());
        for (AssistantMcpToolInfo toolInfo : toolInfos) {
            ToolApproval approval = new ToolApproval(status, toolInfo.getSignature());
            approvals.put(toolInfo.getName(), approval);
        }
        updateSignature();
    }

    @NotNull
    public AssistantToolApprovalStatus getStatus(EntityId serverId, AssistantMcpToolInfo toolInfo) {
        if (!validateIdentity(serverId)) return PROMPTED;

        Map<String, ToolApproval> approvals = tools.get(serverId);
        ToolApproval toolApproval = approvals == null ? null : approvals.get(toolInfo.getName());
        if (toolApproval == null) {
            AssistantToolApprovalStatus serverStatus = servers.get(serverId);
            if (serverStatus == APPROVED) return PROMPTED;
            if (serverStatus != null) return serverStatus;

            return PROMPTED;
        }

        if (toolApproval.status() == APPROVED && !Objects.equals(toolInfo.getSignature(), toolApproval.signature())) return PROMPTED;
        return toolApproval.status();
    }

    public boolean isApproved(EntityId serverId, AssistantMcpToolInfo toolInfo) {
        if (!validateIdentity(serverId)) return false;

        Map<String, ToolApproval> approvals = tools.get(serverId);
        if (approvals == null) return false;

        ToolApproval toolApproval = approvals.get(toolInfo.getName());
        if (toolApproval == null) return false;
        if (toolApproval.status() != APPROVED) return false;

        return Objects.equals(toolInfo.getSignature(), toolApproval.signature());
    }

    public boolean isBlocked(EntityId serverId, AssistantMcpToolInfo toolInfo) {
        if (!validateIdentity(serverId)) return false;

        AssistantToolApprovalStatus toolStatus = getStatus(serverId, toolInfo);
        if (toolStatus == BLOCKED) return true;

        return isBlocked(serverId);
    }

    @NotNull
    public AssistantToolApprovalStatus getStatus(EntityId serverId) {
        if (!validateIdentity(serverId)) return PROMPTED;

        AssistantToolApprovalStatus approvalStatus = servers.get(serverId);
        return approvalStatus == null ? PROMPTED : approvalStatus;
    }

    public boolean isBlocked(EntityId serverId) {
        if (!validateIdentity(serverId)) return false;

        AssistantToolApprovalStatus serverStatus = servers.get(serverId);
        return serverStatus == BLOCKED;
    }

    public boolean isEmpty() {
        return tools.isEmpty() && servers.isEmpty();
    }

    public void validateIdentities() {
        for (EntityId serverId : fingerprints.keySet()) {
            if (!validateIdentity(serverId)) {
                fingerprints.remove(serverId);
                servers.remove(serverId);
                tools.remove(serverId);
                updateSignature();
            }
        }
    }

    @Override
    public void readState(Element element) {
        servers.clear();
        tools.clear();
        fingerprints.clear();
        if (element == null) return;

        Element serversElement = element.getChild("servers");
        List<Element> serverElements = childrenOf(serversElement);
        for (Element serverElement : serverElements) {
            EntityId serverId = constantAttribute(serverElement , "id", EntityId.class);
            String fingerprint = stringAttribute(serverElement, "endpoint-fingerprint");
            if (serverId == null) continue;
            if (fingerprint == null) continue;
            if (fingerprint.isEmpty()) continue;

            fingerprints.put(serverId, fingerprint);
            AssistantToolApprovalStatus approvalStatus = enumAttribute(serverElement, "status", AssistantToolApprovalStatus.class);
            servers.put(serverId, approvalStatus);
        }

        Element toolsElement = element.getChild("tools");
        List<Element> toolElements = childrenOf(toolsElement);
        for (Element toolElement : toolElements) {
            EntityId serverId = constantAttribute(toolElement , "server-id", EntityId.class);
            String fingerprint = stringAttribute(toolElement, "endpoint-fingerprint");
            if (serverId == null) continue;
            if (fingerprint == null) continue;
            if (fingerprint.isEmpty()) continue;

            String existing = fingerprints.putIfAbsent(serverId, fingerprint);
            if (existing != null && !existing.equals(fingerprint)) continue;

            String toolName = stringAttribute(toolElement , "tool-name");
            String signature = stringAttribute(toolElement , "signature");
            AssistantToolApprovalStatus approvalStatus = enumAttribute(toolElement, "status", AssistantToolApprovalStatus.class);
            Map<String, ToolApproval> toolApprovals = tools.computeIfAbsent(serverId, k -> new ConcurrentHashMap<>());
            toolApprovals.put(toolName, new ToolApproval(approvalStatus, signature));
        }
    }

    @Override
    public void writeState(Element element) {
        if (element == null) return;

        if (!servers.isEmpty()) {
            Element serversElement = newElement(element, "servers");
            for (EntityId serverId : servers.keySet()) {
                AssistantToolApprovalStatus approvalStatus = servers.get(serverId);

                Element serverElement = newElement(serversElement, "server");
                setConstantAttribute(serverElement, "id", serverId);
                setStringAttribute(serverElement, "endpoint-fingerprint", fingerprints.get(serverId));
                setEnumAttribute(serverElement, "status", approvalStatus);
            }
        }

        if (!tools.isEmpty()) {
            Element toolsElement = newElement(element, "tools");
            for (EntityId entityId : tools.keySet()) {
                Map<String, ToolApproval> toolApprovals = tools.get(entityId);
                for (String toolName : toolApprovals.keySet()) {
                    ToolApproval approval = toolApprovals.get(toolName);

                    Element toolElement = newElement(toolsElement, "tool");
                    setConstantAttribute(toolElement, "server-id", entityId);
                    setStringAttribute(toolElement, "endpoint-fingerprint", fingerprints.get(entityId));
                    setStringAttribute(toolElement, "tool-name", toolName);
                    setStringAttribute(toolElement, "signature", approval.signature());
                    setEnumAttribute(toolElement, "status", approval.status());
                }
            }
        }
    }

    private record ToolApproval(AssistantToolApprovalStatus status, String signature) {}
}
