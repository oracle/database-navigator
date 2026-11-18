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
import com.dbn.assistant.settings.AssistantSettings;
import com.dbn.assistant.state.AssistantState;
import com.dbn.assistant.state.AssistantStateExtension;
import com.dbn.assistant.tool.approval.AssistantToolApprovalException;
import com.dbn.assistant.tool.event.AssistantToolEvent;
import com.dbn.assistant.tool.event.AssistantToolListener;
import com.dbn.assistant.tool.event.AssistantToolStatus;
import com.dbn.assistant.tool.execution.AssistantToolInvocation;
import com.dbn.assistant.tool.execution.AssistantToolInvocationMonitor;
import com.dbn.assistant.tool.execution.AssistantToolRequest;
import com.dbn.common.event.ProjectEvents;
import com.dbn.common.exception.Exceptions;
import com.dbn.common.util.Json;
import com.intellij.openapi.project.Project;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.service.tool.ToolExecutor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.concurrent.CancellationException;

import static com.dbn.assistant.mcp.AssistantMcpServerToolVerifier.validateIdeMcpArguments;
import static com.dbn.assistant.tool.AssistantToolContents.getMaxToolResponseLength;
import static com.dbn.assistant.tool.AssistantToolContents.isToolResponseContentOversized;
import static com.dbn.assistant.tool.AssistantToolContents.prepareToolResponseContent;
import static com.dbn.assistant.tool.event.AssistantToolStatus.CANCELLED;
import static com.dbn.assistant.tool.event.AssistantToolStatus.COMPLETED;
import static com.dbn.assistant.tool.event.AssistantToolStatus.EXECUTING;
import static com.dbn.assistant.tool.event.AssistantToolStatus.FAILED;
import static com.dbn.assistant.tool.event.AssistantToolStatus.REJECTED;
import static com.dbn.assistant.tool.event.AssistantToolStatus.REQUESTED;
import static com.dbn.common.action.UserDataKeys.ASSISTANT_MCP_SERVER_TOOL_INTERCEPTOR;
import static com.dbn.common.action.UserDataKeys.getUserDataSync;

@Slf4j
public class AssistantMcpServerToolInterceptor extends AssistantStateExtension {
    public AssistantMcpServerToolInterceptor(AssistantState assistantState) {
        super(assistantState);
    }


    public static AssistantMcpServerToolInterceptor get(AssistantState assistantState) {
        return getUserDataSync(assistantState, ASSISTANT_MCP_SERVER_TOOL_INTERCEPTOR,
                () -> new AssistantMcpServerToolInterceptor(assistantState));
    }

    @SneakyThrows
    public String invoke(AssistantMcpServer server, ToolExecutor executor, ToolExecutionRequest request, Object memoryId) {
        AssistantToolInvocation invocation = AssistantToolInvocation.current();
        if (invocation == null) return null;

        Project project = getProject();
        try {
            invocation.getRequest().assertExecutable();
            assertMatchingServer(server, invocation.getMcpServer());
            validateServerIdentity(server, request);
            validateRequestContext(request);

            // initiate request
            handleEvent(project, invocation, REQUESTED, null);

            // wait for approval
            AssistantToolInvocationMonitor monitor = invocation.getMonitor();
            monitor.awaitMcpApproval(server);
            validateServerIdentity(server, request);

            // start execution
            handleEvent(project, invocation, EXECUTING, null);
            String result = monitor.executeTool(() -> {
                validateServerIdentity(server, request);
                return executor.execute(request, memoryId);
            });
            if (isToolResponseContentOversized(result)) {
                throw new IllegalStateException(
                        "Tool result exceeded the maximum allowed size of " + getMaxToolResponseLength() +
                                " characters. Retry with a narrower request, more specific filters, or a smaller result limit.");
            }
            result = prepareToolResponseContent(result);

            // confirm execution
            handleEvent(project, invocation, COMPLETED, null);
            return result;
        } catch (AssistantToolApprovalException e) {
            handleEvent(project, invocation, REJECTED, null);
            throw e;
        } catch (CancellationException e) {
            handleEvent(project, invocation, CANCELLED, e);
            throw new AssistantToolApprovalException("User has cancelled the execution of this tool", e);
        } catch (Throwable t) {
            Throwable exception = Exceptions.unwrap(t);
            handleEvent(project, invocation, FAILED, exception);
            throw exception;
        }
    }

    private void validateServerIdentity(AssistantMcpServer server, ToolExecutionRequest request) {
        AssistantSettings assistantSettings = AssistantSettings.getInstance(getProject());
        AssistantMcpServerBundle servers = assistantSettings.getMcpServerSettings().getMcpServers();
        AssistantMcpServer current = servers.resolveMcpServer(request.name());
        assertMatchingServer(server, current);
    }

    private static void assertMatchingServer(AssistantMcpServer server, AssistantMcpServer expected) {
        if (!server.matchesSignature(expected)) {
            throw new AssistantToolApprovalException("MCP server configuration changed; retry the tool request");
        }
    }

    /**
     * Validates the provided {@link ToolExecutionRequest} against the current project context.
     *
     * @param request the original {@link ToolExecutionRequest} to validate.
     */
    private void validateRequestContext(ToolExecutionRequest request) {
        Project project = getProject();

        AssistantSettings assistantSettings = AssistantSettings.getInstance(project);
        AssistantMcpServerBundle mcpServers = assistantSettings.getMcpServerSettings().getMcpServers();
        AssistantMcpServer mcpServer = mcpServers.resolveMcpServer(request.name());
        if (mcpServer == null) return;
        if (!mcpServer.isIdeMcpServer()) return;

        String argumentsString = request.arguments();
        Map<String, Object> arguments = Json.readAsMap(argumentsString);
        validateIdeMcpArguments(arguments, project.getBasePath());
    }

    public static void handleEvent(Project project, AssistantToolInvocation invocation, AssistantToolStatus status, Throwable exception) {
        invocation.setStatus(status);
        AssistantToolRequest request = invocation.getRequest();
        AssistantToolEvent event = new AssistantToolEvent(request);
        event.setException(exception);
        ProjectEvents.notify(project, AssistantToolListener.TOPIC, l -> l.processEvent(event));
    }

}
