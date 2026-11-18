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
import com.dbn.assistant.mcp.model.AssistantMcpServerBundle;
import com.dbn.assistant.mcp.model.AssistantMcpToolInfo;
import com.dbn.common.EntityId;
import org.jdom.Element;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.dbn.assistant.tool.approval.AssistantToolApprovalStatus.APPROVED;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AssistantMcpToolApprovalsTest {
    @Test
    public void approvalIsBoundToServerAndEndpoint() {
        EntityId id = EntityId.create(false);
        AssistantMcpServer server = server(id, "https://first.example");
        AssistantMcpServer changed = server(id, "https://second.example");
        AssistantMcpServer other = server(EntityId.create(false), "https://first.example");
        AssistantMcpToolInfo tool = tool(server);
        AssistantMcpToolApprovals approvals = new AssistantMcpToolApprovals();

        approvals.setStatus(server, tool, APPROVED);

        assertTrue(approvals.isApproved(server, tool));
        assertFalse(approvals.isApproved(changed, tool));
        assertFalse(approvals.isApproved(other, tool));
    }

    @Test
    public void persistedApprovalIsBoundToItsEndpoint() {
        EntityId id = EntityId.create(false);
        AssistantMcpServer server = server(id, "https://first.example");
        AssistantMcpToolInfo tool = tool(server);
        AssistantMcpToolApprovals approvals = new AssistantMcpToolApprovals();
        approvals.setStatus(server, tool, APPROVED);
        Element state = new Element("approvals");
        approvals.writeState(state);

        AssistantMcpToolApprovals restored = new AssistantMcpToolApprovals();
        restored.readState(state);
        assertTrue(restored.isApproved(server, tool));
        assertFalse(restored.isApproved(server(id, "https://second.example"), tool));

        restored.validateIdentities(ignored -> server(id, "https://second.example"));
        assertFalse(restored.isApproved(server, tool));
    }

    @Test
    public void toolMetadataFromAnotherEndpointCannotBeApproved() {
        EntityId id = EntityId.create(false);
        AssistantMcpServer first = server(id, "https://first.example");
        AssistantMcpServer second = server(id, "https://second.example");
        AssistantMcpToolInfo firstTool = tool(first);
        AssistantMcpToolApprovals approvals = new AssistantMcpToolApprovals();

        approvals.setStatus(second, firstTool, APPROVED);

        assertFalse(approvals.isApproved(second, firstTool));
        assertFalse(approvals.isApproved(second, tool(second)));
    }

    @Test
    public void concurrentApprovalsRemainBoundToTheirEndpoint() throws Exception {
        EntityId id = EntityId.create(false);
        AssistantMcpServer first = server(id, "https://first.example");
        AssistantMcpServer second = server(id, "https://second.example");
        AssistantMcpToolInfo firstTool = tool(first);
        AssistantMcpToolInfo secondTool = tool(second);
        AssistantMcpToolApprovals approvals = new AssistantMcpToolApprovals();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> writer = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 1000; i++) approvals.setStatus(first, firstTool, APPROVED);
                return null;
            });
            Future<?> reader = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 1000; i++) assertFalse(approvals.isApproved(second, secondTool));
                return null;
            });
            start.countDown();
            writer.get();
            reader.get();
            assertTrue(approvals.isApproved(first, firstTool));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void legacyApprovalWithoutFingerprintIsIgnored() {
        EntityId id = EntityId.create(false);
        AssistantMcpServer server = server(id, "https://first.example");
        AssistantMcpToolApprovals original = new AssistantMcpToolApprovals();
        original.setStatus(server, tool(server), APPROVED);
        Element state = new Element("approvals");
        original.writeState(state);
        state.getChild("tools").getChildren().get(0).removeAttribute("endpoint-fingerprint");

        AssistantMcpToolApprovals restored = new AssistantMcpToolApprovals();
        restored.readState(state);
        assertFalse(restored.isApproved(server, tool(server)));
    }

    @Test
    public void duplicateAndReservedServerIdsAreRejected() {
        EntityId id = EntityId.create(false);
        AssistantMcpServer first = server(id, "https://first.example");
        AssistantMcpServer second = server(id, "https://second.example");
        assertFalse(AssistantMcpServerBundle.hasValidIdentities(List.of(first, second)));
        assertFalse(AssistantMcpServerBundle.hasValidIdentities(List.of(server(AssistantMcpServer.IDE_MCP_SERVER_ID, "https://first.example"))));
    }

    private static AssistantMcpServer server(EntityId id, String url) {
        AssistantMcpServer server = new AssistantMcpServer(id);
        server.setUrl(url);
        return server;
    }

    private static AssistantMcpToolInfo tool(AssistantMcpServer server) {
        return AssistantMcpToolInfo.builder().serverId(server.getId()).serverFingerprint(server.getEndpointFingerprint()).name("tool").signature("contract").build();
    }
}
