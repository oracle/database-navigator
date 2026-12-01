/*
 * Copyright 2024 Oracle and/or its affiliates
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

package com.dbn.execution.statement;

import com.dbn.DatabaseNavigator;
import com.dbn.common.action.UserDataKeys;
import com.dbn.common.component.PersistentState;
import com.dbn.common.component.ProjectComponentBase;
import com.dbn.common.consumer.ListCollector;
import com.dbn.common.dispose.Disposer;
import com.dbn.common.dispose.Failsafe;
import com.dbn.common.event.ProjectEvents;
import com.dbn.common.thread.Dispatch;
import com.dbn.common.thread.Progress;
import com.dbn.common.util.CollectionUtil;
import com.dbn.common.util.Context;
import com.dbn.common.util.Dialogs;
import com.dbn.common.util.Documents;
import com.dbn.common.util.Editors;
import com.dbn.common.util.Strings;
import com.dbn.common.util.UserDataUtil;
import com.dbn.connection.ConnectionAction;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.DatabaseType;
import com.dbn.connection.ConnectionId;
import com.dbn.connection.SchemaId;
import com.dbn.connection.SessionId;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.connection.mapping.FileConnectionContextManager;
import com.dbn.debugger.DBDebuggerType;
import com.dbn.diagnostics.Diagnostics;
import com.dbn.editor.console.SQLConsoleEditor;
import com.dbn.editor.ddl.DDLFileEditor;
import com.dbn.execution.ExecutionStatus;
import com.dbn.execution.common.options.ExecutionEngineSettings;
import com.dbn.execution.statement.options.StatementExecutionSettings;
import com.dbn.execution.statement.processor.StatementExecutionBasicProcessor;
import com.dbn.execution.statement.processor.StatementExecutionCursorProcessor;
import com.dbn.execution.statement.processor.StatementExecutionProcessor;
import com.dbn.execution.statement.result.ui.PendingTransactionDialog;
import com.dbn.execution.statement.variables.StatementExecutionVariable;
import com.dbn.execution.statement.variables.StatementExecutionVariableTypes;
import com.dbn.execution.statement.variables.StatementExecutionVariables;
import com.dbn.execution.statement.variables.StatementExecutionVariablesBundle;
import com.dbn.execution.statement.variables.ui.StatementExecutionInputsDialog;
import com.dbn.language.common.DBLanguagePsiFile;
import com.dbn.language.common.psi.BasePsiElement.MatchType;
import com.dbn.language.common.psi.ChameleonPsiElement;
import com.dbn.language.common.psi.ExecVariablePsiElement;
import com.dbn.language.common.psi.ExecutablePsiElement;
import com.dbn.language.common.psi.PsiUtil;
import com.dbn.language.common.psi.RootPsiElement;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.PsiDocumentTransactionListener;
import lombok.Getter;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.dbn.common.component.Components.projectService;
import static com.dbn.common.dispose.Checks.isNotValid;
import static com.dbn.common.dispose.Failsafe.guarded;
import static com.dbn.common.dispose.Failsafe.nd;
import static com.dbn.common.notification.NotificationCategory.EXECUTION;
import static com.dbn.common.util.Messages.showQuestionDialog;
import static com.dbn.connection.ConnectionHandler.isLiveConnection;
import static com.dbn.nls.NlsResources.txt;
import static java.util.Collections.emptyList;

@State(
    name = StatementExecutionManager.COMPONENT_NAME,
    storages = @Storage(DatabaseNavigator.STORAGE_FILE)
)
@Getter
public class StatementExecutionManager extends ProjectComponentBase implements PersistentState {
    public static final String COMPONENT_NAME = "DBNavigator.Project.StatementExecutionManager";

    private static final String[] OPTIONS_MULTIPLE_STATEMENT_EXEC = new String[]{
            txt("msg.execution.button.ExecuteAll"),
            txt("msg.execution.button.ExecuteAllFromCaret"),
            txt("msg.shared.button.Cancel")};

    private final StatementExecutionVariables executionVariables;
    private final StatementExecutionVariableTypes executionVariableTypes;

    private static final AtomicInteger RESULT_SEQUENCE = new AtomicInteger(0);

    private StatementExecutionManager(@NotNull Project project) {
        super(project, COMPONENT_NAME);
        executionVariables = new StatementExecutionVariables(project);
        executionVariableTypes = new StatementExecutionVariableTypes();

        Disposer.register(this, executionVariables);
        ProjectEvents.subscribe(project, this, PsiDocumentTransactionListener.TOPIC, psiDocumentTransactionListener());
    }

    @NotNull
    private PsiDocumentTransactionListener psiDocumentTransactionListener() {
        return new PsiDocumentTransactionListener() {
            @Override
            public void transactionStarted(@NotNull Document document, @NotNull PsiFile file) {
            }

            @Override
            public void transactionCompleted(@NotNull Document document, @NotNull PsiFile file) {
                guarded(file, f -> {
                    Project project = f.getProject();
                    VirtualFile virtualFile = f.getVirtualFile();
                    if (virtualFile.isInLocalFileSystem()) {
                        List<FileEditor> scriptFileEditors = Editors.getScriptFileEditors(project, virtualFile);
                        for (FileEditor scriptFileEditor : scriptFileEditors) {
                            refreshEditorExecutionProcessors(scriptFileEditor);
                        }
                    } else {
                        FileEditorManager fileEditorManager = FileEditorManager.getInstance(project);
                        FileEditor[] fileEditors = fileEditorManager.getAllEditors(virtualFile);
                        for (FileEditor fileEditor : fileEditors) {
                            if (fileEditor instanceof DDLFileEditor || fileEditor instanceof SQLConsoleEditor) {
                                refreshEditorExecutionProcessors(fileEditor);
                            }
                        }
                    }
                });
            }
        };
    }


    @Nullable
    public StatementExecutionQueue getExecutionQueue(ConnectionId connectionId, SessionId sessionId) {
        ConnectionHandler connection = nd(ConnectionHandler.get(connectionId));
        return isLiveConnection(connection) ? connection.getExecutionQueue(sessionId) : null;
    }

    public static StatementExecutionManager getInstance(@NotNull Project project) {
        return projectService(project, StatementExecutionManager.class);
    }

    public void cacheVariable(VirtualFile virtualFile, StatementExecutionVariable variable) {
        executionVariables.cacheVariable(virtualFile, variable);
    }

    private void refreshEditorExecutionProcessors(@NotNull FileEditor textEditor) {
        VirtualFile virtualFile = textEditor.getFile();
        List<StatementExecutionProcessor> executionProcessors = getExecutionProcessors(virtualFile);
        if (executionProcessors.isEmpty()) return;

        for (StatementExecutionProcessor executionProcessor : executionProcessors) {
            executionProcessor.unbind();
        }

        bindExecutionProcessors(virtualFile, MatchType.STRONG);
        bindExecutionProcessors(virtualFile, MatchType.CACHED);
        bindExecutionProcessors(virtualFile, MatchType.SOFT);

        List<StatementExecutionProcessor> removeList = null;
        for (StatementExecutionProcessor executionProcessor : executionProcessors) {
            if (executionProcessor.getCachedExecutable() == null) {
                if (removeList == null) removeList = new ArrayList<>();
                removeList.add(executionProcessor);
            }
        }

        if (removeList != null) {
            executionProcessors.removeAll(removeList);
        }
    }

    @NotNull
    private List<StatementExecutionProcessor> getExecutionProcessors(@NotNull VirtualFile virtualFile) {
        return UserDataUtil.ensure(
                virtualFile,
                UserDataKeys.STATEMENT_EXECUTION_PROCESSORS,
                () -> CollectionUtil.createConcurrentList());
    }

    private void bindExecutionProcessors(VirtualFile virtualFile, MatchType matchType) {
        PsiFile psiFile = PsiUtil.getPsiFile(getProject(), virtualFile);
        if (psiFile == null) return;

        PsiElement child = psiFile.getFirstChild();
        while (child != null) {
            if (child instanceof RootPsiElement root) {
                for (ExecutablePsiElement executable: root.getExecutablePsiElements()) {
                    if (matchType == MatchType.CACHED) {
                        StatementExecutionProcessor executionProcessor = executable.getExecutionProcessor();
                        if (executionProcessor != null && !executionProcessor.isBound() && executionProcessor.isQuery() == executable.isQuery()) {
                            executionProcessor.bind(executable);
                        }
                    } else {
                        StatementExecutionProcessor executionProcessor = findExecutionProcessor(executable, virtualFile, matchType);
                        if (executionProcessor != null) {
                            executionProcessor.bind(executable);
                        }
                    }
                }
            }
            child = child.getNextSibling();
        }
    }

    private StatementExecutionProcessor findExecutionProcessor(ExecutablePsiElement executablePsiElement, VirtualFile virtualFile, MatchType matchType) {
        List<StatementExecutionProcessor> executionProcessors = getExecutionProcessors(virtualFile);

        for (StatementExecutionProcessor executionProcessor : executionProcessors) {
            if (executionProcessor.isBound()) continue;

            ExecutablePsiElement execPsiElement = executionProcessor.getExecutionInput().getExecutablePsiElement();
            if (execPsiElement != null && execPsiElement.matches(executablePsiElement, matchType)) {
                return executionProcessor;
            }
        }
        return null;
    }

    /*********************************************************
     *                       Execution                       *
     *********************************************************/
    public void debugExecute(@NotNull StatementExecutionProcessor executionProcessor, @NotNull DBNConnection connection) throws SQLException {
        try {
            executionProcessor.execute(connection, true);
        } finally {
            DBLanguagePsiFile file = executionProcessor.getPsiFile();
            Documents.refreshEditorAnnotations(file);
        }
    }

    public void executeStatement(@NotNull StatementExecutionProcessor executionProcessor, DataContext dataContext) {
        executeStatements(
                executionProcessor.getVirtualFile(),
                Collections.singletonList(executionProcessor),
                dataContext);
    }

    private void executeStatements(@Nullable VirtualFile virtualFile, List<StatementExecutionProcessor> executionProcessors, DataContext dataContext) {
        if (isNotValid(virtualFile) || executionProcessors.isEmpty()) return;

        guarded(() -> {
            FileConnectionContextManager contextManager = FileConnectionContextManager.getInstance(getProject());
            contextManager.selectConnectionAndSchema(
                    virtualFile,
                    dataContext,
                    () -> ConnectionAction.invoke(
                            txt("msg.execution.title.StatementExecution"), true,
                            contextManager.getConnection(virtualFile),
                            action -> promptExecutionDialogs(executionProcessors, DBDebuggerType.NONE,
                                    () -> executeStatements(executionProcessors))));

        });
    }

    private void executeStatements(List<StatementExecutionProcessor> executionProcessors) {
        for (StatementExecutionProcessor executionProcessor : executionProcessors) {
            StatementExecutionContext context = executionProcessor.getExecutionContext();
            StatementExecutionInput executionInput = executionProcessor.getExecutionInput();
            SessionId sessionId = executionInput.getTargetSessionId();
            ConnectionId connectionId = executionInput.getConnectionId();
            if (context.isNot(ExecutionStatus.EXECUTING) && context.isNot(ExecutionStatus.QUEUED)) {
                if (sessionId == SessionId.POOL) {
                    Progress.background(getProject(), executionInput, true,
                            txt("prc.execution.title.ExecutingStatement"),
                            txt("prc.execution.text.ExecutingStatement", executionInput.getStatementDescription()),
                            progress -> process(executionProcessor));
                } else {
                    StatementExecutionQueue queue = getExecutionQueue(connectionId, sessionId);
                    if (queue != null && !queue.contains(executionProcessor)) {
                        queue.queue(executionProcessor);
                    }
                }
            }
        }
    }

    public void process(StatementExecutionProcessor executionProcessor) {
        String statementName = executionProcessor.getStatementName();
        try {
            DBNConnection conn = null;
            try {
                StatementExecutionInput executionInput = executionProcessor.getExecutionInput();
                SchemaId schema = executionInput.getTargetSchemaId();
                ConnectionHandler connection = Failsafe.nn(executionProcessor.getConnection());
                conn = connection.getConnection(executionInput.getTargetSessionId(), schema);
            } catch (SQLException e) {
                Diagnostics.conditionallyLog(e);
                sendErrorNotification(EXECUTION,  txt("ntf.execution.error.ExecutionConnectivityError", statementName, e));

                StatementExecutionContext context = executionProcessor.getExecutionContext();
                context.reset();
            }

            if (conn != null) {
                executionProcessor.execute(conn, false);
            }
        } catch (ProcessCanceledException e) {
            Diagnostics.conditionallyLog(e);
        } catch (SQLException e) {
            Diagnostics.conditionallyLog(e);
            sendErrorNotification(EXECUTION, txt("ntf.execution.error.ExecutionError", statementName, e));
        } finally {
            Documents.refreshEditorAnnotations(executionProcessor.getPsiFile());
        }
    }

    public void executeStatementAtCursor(@NotNull FileEditor fileEditor) {
        Editor editor = Editors.getEditor(fileEditor);
        if (isNotValid(editor)) return;

        DataContext dataContext = Context.getDataContext(editor);
        StatementExecutionProcessor executionProcessor = getExecutionProcessorAtCursor(fileEditor);
        if (executionProcessor != null) {
            executeStatement(executionProcessor, dataContext);
        } else {
            showQuestionDialog(
                    getProject(),
                    txt("msg.execution.title.MultipleStatementExecution"),
                    txt("msg.execution.question.MultipleStatementExecution"),
                    OPTIONS_MULTIPLE_STATEMENT_EXEC, 0,
                    (option) -> {
                        if (option == 0 || option == 1) {
                            int offset = option == 0 ? 0 : editor.getCaretModel().getOffset();
                            List<StatementExecutionProcessor> executionProcessors = getExecutionProcessorsFromOffset(fileEditor, offset);
                            VirtualFile virtualFile = Documents.getVirtualFile(editor);
                            executeStatements(virtualFile, executionProcessors, dataContext);
                        }
                    });
        }

    }

    public void promptExecutionDialog(
            @NotNull StatementExecutionProcessor executionProcessor,
            @NotNull DBDebuggerType debuggerType,
            @NotNull Runnable callback) {
        promptExecutionDialogs(
                Collections.singletonList(executionProcessor),
                debuggerType,
                callback);

    }

    private void promptExecutionDialogs(
            @NotNull List<StatementExecutionProcessor> processors,
            @NotNull DBDebuggerType debuggerType,
            @NotNull Runnable callback) {

        Dispatch.run(() -> {
            if (promptExecutionDialogs(processors, debuggerType)) {
                callback.run();
            }
        });
    }

    private boolean promptExecutionDialogs(@NotNull List<StatementExecutionProcessor> executionProcessors, DBDebuggerType debuggerType) {
        Map<String, StatementExecutionVariable> variableCache = new HashMap<>();
        boolean reuseVariables = false;
        boolean bulkExecution = executionProcessors.size() > 1;

        StatementExecutionSettings executionSettings = ExecutionEngineSettings.getInstance(getProject()).getStatementExecutionSettings();

        for (StatementExecutionProcessor executionProcessor : executionProcessors) {
            executionProcessor.initExecutionInput(bulkExecution);
            StatementExecutionInput executionInput = executionProcessor.getExecutionInput();
            ListCollector<ExecVariablePsiElement> psiElements = ListCollector.basic();
            ExecutablePsiElement executablePsiElement = executionInput.getExecutablePsiElement();
            if (executablePsiElement != null) {
                executablePsiElement.collectExecVariablePsiElements(psiElements);
            }

            StatementExecutionVariablesBundle executionVariables = executionInput.getExecutionVariables();
            if (psiElements.isEmpty()) {
                executionVariables = null;
                executionInput.setExecutionVariables(null);
            } else {
                List<ExecVariablePsiElement> varPsiElements = psiElements.elements();
                if (executionVariables == null){
                    executionVariables = new StatementExecutionVariablesBundle(varPsiElements);
                    executionInput.setExecutionVariables(executionVariables);
                }
                executionVariables.initialize(varPsiElements);
            }

            if (executionVariables != null) {
                if (reuseVariables) {
                    executionVariables.populate(variableCache, true);
                }

                if (!(reuseVariables && executionVariables.isProvided())) {
                    StatementExecutionInputsDialog dialog = new StatementExecutionInputsDialog(executionProcessor, debuggerType, bulkExecution);
                    dialog.show();
                    if (dialog.getExitCode() != DialogWrapper.OK_EXIT_CODE) {
                        return false;
                    } else {
                        reuseVariables = dialog.isReuseVariables();
                        if (reuseVariables) {
                            List<StatementExecutionVariable> variables = executionVariables.getVariables();
                            for (StatementExecutionVariable variable : variables) {
                                variableCache.put(variable.getName(), variable);
                            }
                        } else {
                            variableCache.clear();
                        }
                    }
                }
            } else if (executionSettings.isPromptExecution() || debuggerType.isDebug()) {
                StatementExecutionInputsDialog dialog = new StatementExecutionInputsDialog(executionProcessor, debuggerType, bulkExecution);
                dialog.show();
                if (dialog.getExitCode() != DialogWrapper.OK_EXIT_CODE) {
                    return false;
                }
            }
        }

        return true;
    }

    public void promptPendingTransactionDialog(StatementExecutionProcessor executionProcessor) {
        StatementExecutionContext context = executionProcessor.getExecutionContext();
        context.set(ExecutionStatus.PROMPTED, true);
        Dispatch.run(() -> {
            try {
                Dialogs.show(() -> new PendingTransactionDialog(executionProcessor));
            } finally {
                executionProcessor.postExecute();
                context.set(ExecutionStatus.PROMPTED, false);
            }
        });
    }

    @Nullable
    private StatementExecutionProcessor getExecutionProcessorAtCursor(@NotNull FileEditor fileEditor) {
        Editor editor = Editors.getEditor(fileEditor);
        if (editor == null) return null;

        PsiFile psiFile = Documents.getFile(editor);
        if (psiFile instanceof DBLanguagePsiFile file) {
            String selection = editor.getSelectionModel().getSelectedText();
            if (Strings.isNotEmptyOrSpaces(selection)) {
                return new StatementExecutionCursorProcessor(getProject(), file, selection, RESULT_SEQUENCE.incrementAndGet());
            }

            ExecutablePsiElement executablePsiElement = PsiUtil.lookupExecutableAtCaret(editor, true);
            if (executablePsiElement != null) {
                return getExecutionProcessor(executablePsiElement, true);
            }
        }
        return null;
    }

    private List<StatementExecutionProcessor> getExecutionProcessorsFromOffset(@NotNull FileEditor fileEditor, int offset) {
        Editor editor = Editors.getEditor(fileEditor);
        if (editor == null) return emptyList();


        PsiFile psiFile = Documents.getFile(editor);
        if (psiFile instanceof DBLanguagePsiFile file) {
            List<StatementExecutionProcessor> executionProcessors = new ArrayList<>();
            PsiElement child = file.getFirstChild();
            while (child != null) {
                if (child instanceof ChameleonPsiElement chameleonPsiElement) {
                    for (ExecutablePsiElement executable : chameleonPsiElement.getExecutablePsiElements()) {
                        StatementExecutionProcessor executionProcessor = getExecutionProcessor(executable, true);
                        executionProcessors.add(executionProcessor);
                    }

                }
                if (child instanceof RootPsiElement root) {

                    for (ExecutablePsiElement executable: root.getExecutablePsiElements()) {
                        if (executable.getTextOffset() > offset) {
                            StatementExecutionProcessor executionProcessor = getExecutionProcessor(executable, true);
                            executionProcessors.add(executionProcessor);
                        }
                    }
                }
                child = child.getNextSibling();
            }
            return executionProcessors;
        }
        return emptyList();
    }

    @Nullable
    public StatementExecutionProcessor getExecutionProcessor(@NotNull ExecutablePsiElement executablePsiElement, boolean create) {
        VirtualFile virtualFile = executablePsiElement.getFile().getVirtualFile();
        List<StatementExecutionProcessor> executionProcessors = getExecutionProcessors(virtualFile);
        for (StatementExecutionProcessor executionProcessor : executionProcessors) {
            if (executablePsiElement == executionProcessor.getCachedExecutable()) {
                return executionProcessor;
            }
        }

        return create ? createExecutionProcessor(executionProcessors, executablePsiElement) : null;
    }

    /**
     * Generic JDBC connections are parsed with the ISO-92 grammar, which often fails to recognize
     * vendor-specific queries as such. Execute their statements with the cursor processor
     * (same as executing a text selection), so any result set returned by the driver is displayed.
     */
    private static boolean isGenericConnection(@NotNull ExecutablePsiElement executablePsiElement) {
        ConnectionHandler connection = executablePsiElement.getConnection();
        return connection != null && connection.getDatabaseType() == DatabaseType.GENERIC;
    }

    private StatementExecutionProcessor createExecutionProcessor(List<StatementExecutionProcessor> executionProcessors, @NotNull ExecutablePsiElement executablePsiElement) {
        Project project = getProject();
        int index = RESULT_SEQUENCE.incrementAndGet();
        StatementExecutionBasicProcessor executionProcessor =
                executablePsiElement.isQuery() || isGenericConnection(executablePsiElement) ?
                        new StatementExecutionCursorProcessor(project, executablePsiElement, index) :
                        new StatementExecutionBasicProcessor(project, executablePsiElement, index);
        executionProcessors.add(executionProcessor);
        executablePsiElement.setExecutionProcessor(executionProcessor);
        return executionProcessor;
    }

    /*********************************************
     *            PersistentStateComponent       *
     *********************************************/
    @Override
    public void writeState(Element element) {
        super.writeState(element);
        executionVariables.writeState(element);
        executionVariableTypes.writeState(element);
    }

    @Override
    public void readState(@NotNull Element element) {
        super.readState(element);
        executionVariables.readState(element);
        executionVariableTypes.readState(element);
    }
}
