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

import com.dbn.assistant.mcp.model.AssistantMcpServer;
import com.dbn.assistant.mcp.model.AssistantMcpToolInfo;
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
    private final Map<ServerIdentity, AssistantToolApprovalStatus> servers = new ConcurrentHashMap<>();
    private final Map<ServerIdentity, Map<String, ToolApproval>> tools = new ConcurrentHashMap<>();
    private final AtomicInteger signature = new AtomicInteger();

    private void updateSignature() {
        signature.incrementAndGet();
    }

    @Override
    public int getSignature() {
        return signature.get();
    }

    public void setStatus(AssistantMcpServer server, AssistantMcpToolInfo toolInfo, AssistantToolApprovalStatus status) {
        ServerIdentity identity = ServerIdentity.of(server);
        if (identity == null) return;
        if (!identity.matches(toolInfo)) return;
        Map<String, ToolApproval> approvals = tools.computeIfAbsent(identity, k -> new ConcurrentHashMap<>());
        approvals.put(toolInfo.getName(), new ToolApproval(status, toolInfo.getSignature()));
        updateSignature();
    }

    public void setStatus(AssistantMcpServer server, AssistantToolApprovalStatus status) {
        ServerIdentity identity = ServerIdentity.of(server);
        if (identity == null) return;
        servers.put(identity, status);
        tools.remove(identity);
        updateSignature();
    }

    public void setStatus(AssistantMcpServer server, List<AssistantMcpToolInfo> toolInfos, AssistantToolApprovalStatus status) {
        ServerIdentity identity = ServerIdentity.of(server);
        if (identity == null) return;
        if (status == APPROVED) {
            servers.put(identity, status);
        } else {
            servers.remove(identity);
        }
        Map<String, ToolApproval> approvals = tools.computeIfAbsent(identity, k -> new ConcurrentHashMap<>());
        for (AssistantMcpToolInfo toolInfo : toolInfos) {
            if (!identity.matches(toolInfo)) continue;
            approvals.put(toolInfo.getName(), new ToolApproval(status, toolInfo.getSignature()));
        }
        updateSignature();
    }

    @NotNull
    public AssistantToolApprovalStatus getStatus(AssistantMcpServer server, AssistantMcpToolInfo toolInfo) {
        ServerIdentity identity = ServerIdentity.of(server);
        if (identity == null) return PROMPTED;
        if (!identity.matches(toolInfo)) return PROMPTED;
        Map<String, ToolApproval> approvals = tools.get(identity);
        ToolApproval toolApproval = approvals == null ? null : approvals.get(toolInfo.getName());
        if (toolApproval == null) {
            AssistantToolApprovalStatus serverStatus = servers.get(identity);
            if (serverStatus == APPROVED) return PROMPTED;
            return serverStatus == null ? PROMPTED : serverStatus;
        }
        if (toolApproval.status() == APPROVED && !Objects.equals(toolInfo.getSignature(), toolApproval.signature())) return PROMPTED;
        return toolApproval.status();
    }

    public boolean isApproved(AssistantMcpServer server, AssistantMcpToolInfo toolInfo) {
        ServerIdentity identity = ServerIdentity.of(server);
        if (identity == null) return false;
        if (!identity.matches(toolInfo)) return false;
        Map<String, ToolApproval> approvals = tools.get(identity);
        if (approvals == null) return false;
        ToolApproval approval = approvals.get(toolInfo.getName());
        if (approval == null || approval.status() != APPROVED) return false;
        return Objects.equals(toolInfo.getSignature(), approval.signature());
    }

    public boolean isBlocked(AssistantMcpServer server, AssistantMcpToolInfo toolInfo) {
        return getStatus(server, toolInfo) == BLOCKED || isBlocked(server);
    }

    @NotNull
    public AssistantToolApprovalStatus getStatus(AssistantMcpServer server) {
        ServerIdentity identity = ServerIdentity.of(server);
        if (identity == null) return PROMPTED;
        AssistantToolApprovalStatus status = servers.get(identity);
        return status == null ? PROMPTED : status;
    }

    public boolean isBlocked(AssistantMcpServer server) {
        return getStatus(server) == BLOCKED;
    }

    public boolean isEmpty() {
        return tools.isEmpty() && servers.isEmpty();
    }

    public void validateIdentities(Function<EntityId, AssistantMcpServer> resolver) {
        boolean changed = servers.keySet().removeIf(identity -> !identity.matches(resolver.apply(identity.id())));
        changed |= tools.keySet().removeIf(identity -> !identity.matches(resolver.apply(identity.id())));
        if (changed) updateSignature();
    }

    @Override
    public void readState(Element element) {
        servers.clear();
        tools.clear();
        if (element == null) return;
        for (Element serverElement : childrenOf(element.getChild("servers"))) {
            ServerIdentity identity = ServerIdentity.read(serverElement, "id");
            if (identity == null) continue;
            AssistantToolApprovalStatus status = enumAttribute(serverElement, "status", AssistantToolApprovalStatus.class);
            if (status != null) servers.put(identity, status);
        }
        for (Element toolElement : childrenOf(element.getChild("tools"))) {
            ServerIdentity identity = ServerIdentity.read(toolElement, "server-id");
            if (identity == null) continue;
            String name = stringAttribute(toolElement, "tool-name");
            String toolSignature = stringAttribute(toolElement, "signature");
            AssistantToolApprovalStatus status = enumAttribute(toolElement, "status", AssistantToolApprovalStatus.class);
            if (name == null || status == null) continue;
            tools.computeIfAbsent(identity, k -> new ConcurrentHashMap<>()).put(name, new ToolApproval(status, toolSignature));
        }
        updateSignature();
    }

    @Override
    public void writeState(Element element) {
        if (element == null) return;
        if (!servers.isEmpty()) {
            Element serversElement = newElement(element, "servers");
            servers.forEach((identity, status) -> {
                Element serverElement = newElement(serversElement, "server");
                identity.write(serverElement, "id");
                setEnumAttribute(serverElement, "status", status);
            });
        }
        if (!tools.isEmpty()) {
            Element toolsElement = newElement(element, "tools");
            tools.forEach((identity, approvals) -> approvals.forEach((name, approval) -> {
                Element toolElement = newElement(toolsElement, "tool");
                identity.write(toolElement, "server-id");
                setStringAttribute(toolElement, "tool-name", name);
                setStringAttribute(toolElement, "signature", approval.signature());
                setEnumAttribute(toolElement, "status", approval.status());
            }));
        }
    }

    private record ServerIdentity(EntityId id, String fingerprint) {
        private static ServerIdentity of(AssistantMcpServer server) {
            if (server == null || server.getId() == null) return null;
            return new ServerIdentity(server.getId(), server.getEndpointFingerprint());
        }

        private static ServerIdentity read(Element element, String idAttribute) {
            EntityId id = constantAttribute(element, idAttribute, EntityId.class);
            String fingerprint = stringAttribute(element, "endpoint-fingerprint");
            if (id == null) return null;
            if (fingerprint == null || fingerprint.isEmpty()) return null;
            return new ServerIdentity(id, fingerprint);
        }

        private boolean matches(AssistantMcpServer server) {
            return equals(of(server));
        }

        private boolean matches(AssistantMcpToolInfo toolInfo) {
            if (toolInfo == null) return false;
            if (!id.equals(toolInfo.getServerId())) return false;
            return fingerprint.equals(toolInfo.getServerFingerprint());
        }

        private void write(Element element, String idAttribute) {
            setConstantAttribute(element, idAttribute, id);
            setStringAttribute(element, "endpoint-fingerprint", fingerprint);
        }
    }

    private record ToolApproval(AssistantToolApprovalStatus status, String signature) {}
}
