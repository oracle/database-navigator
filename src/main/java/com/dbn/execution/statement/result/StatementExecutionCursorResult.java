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

package com.dbn.execution.statement.result;

import com.dbn.common.action.DataKeys;
import com.dbn.common.thread.Progress;
import com.dbn.connection.ConnectionAction;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.SchemaId;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.connection.jdbc.DBNPreparedStatement;
import com.dbn.connection.jdbc.DBNResultSet;
import com.dbn.data.grid.ui.table.resultSet.ResultSetTable;
import com.dbn.data.model.resultSet.ResultSetDataModel;
import com.dbn.execution.ExecutionStatus;
import com.dbn.execution.common.options.ExecutionEngineSettings;
import com.dbn.execution.statement.StatementExecutionContext;
import com.dbn.execution.statement.StatementExecutionInput;
import com.dbn.execution.statement.options.StatementExecutionSettings;
import com.dbn.execution.statement.processor.StatementExecutionCursorProcessor;
import com.dbn.execution.statement.processor.StatementExecutionProcessor;
import com.dbn.execution.statement.result.ui.StatementExecutionResultForm;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;

import static com.dbn.common.dispose.Checks.isNotValid;
import static com.dbn.common.dispose.Checks.isValid;
import static com.dbn.common.dispose.Failsafe.nd;
import static com.dbn.common.util.Messages.showErrorDialog;
import static com.dbn.diagnostics.Diagnostics.conditionallyLog;
import static com.dbn.execution.ExecutionResourceLimits.DEFAULT_RESULT_SET_FETCH_BLOCK_SIZE;
import static com.dbn.execution.ExecutionResourceLimits.normalizeResultSetFetchBlockSize;
import static com.dbn.nls.NlsResources.txt;

public class StatementExecutionCursorResult extends StatementExecutionBasicResult {
    private ResultSetDataModel<?, ?> dataModel;

    public StatementExecutionCursorResult(
            @NotNull StatementExecutionProcessor executionProcessor,
            @NotNull String resultName,
            DBNResultSet resultSet,
            int updateCount) throws SQLException {
        super(executionProcessor, resultName, updateCount);

        ConnectionHandler connection = nd(executionProcessor.getConnection());
        int fetchBlockSize = executionProcessor.getExecutionInput().getResultSetFetchBlockSize();
        dataModel = new ResultSetDataModel<>(resultSet, connection, fetchBlockSize);
    }

    private StatementExecutionSettings getQueryExecutionSettings() {
        ExecutionEngineSettings settings = ExecutionEngineSettings.getInstance(getProject());
        return settings.getStatementExecutionSettings();
    }

    public StatementExecutionCursorResult(
            StatementExecutionProcessor executionProcessor,
            @NotNull String resultName,
            int updateCount) throws SQLException {
        super(executionProcessor, resultName, updateCount);
    }

    @Override
    @NotNull
    public StatementExecutionCursorProcessor getExecutionProcessor() {
        return (StatementExecutionCursorProcessor) super.getExecutionProcessor();
    }

    public void reload() {
        StatementExecutionCursorProcessor executionProcessor = getExecutionProcessor();
        ConnectionAction.invoke(txt("msg.execution.title.ReloadingData"), false, executionProcessor, action -> {
            Progress.background(getProject(), action, false,
                    txt("prc.execution.title.LoadingData"),
                    txt("prc.execution.text.LoadingResultFor", executionProcessor.getStatementName()),
                    progress -> {
                        StatementExecutionResultForm resultForm = getForm();
                        if (isNotValid(resultForm)) return;

                        StatementExecutionContext context = executionProcessor.initExecutionContext();
                        context.set(ExecutionStatus.EXECUTING, true);
                        executionProcessor.refreshEditorGutter();

                        try {
                            resultForm.highlightLoading(true);
                            StatementExecutionInput executionInput = getExecutionInput();
                            try {
                                ConnectionHandler connection = getConnection();
                                SchemaId currentSchema = getDatabaseSchema();
                                DBNConnection conn = connection.getMainConnection(currentSchema);

                                String statementText = executionInput.getExecutableStatementText();
                                DBNPreparedStatement<?> statement = conn.prepareStatement(statementText);
                                context.setStatement(statement);

                                executionInput.bindExecutionVariables(connection, statement);

                                statement.setQueryTimeout(executionInput.getExecutionTimeout());
                                statement.setFetchSize(executionInput.getResultSetFetchBlockSize());
                                statement.execute();

                                DBNResultSet resultSet = statement.getResultSet();
                                if (resultSet != null) {
                                    loadResultSet(resultSet);
                                }
                            } catch (final SQLException e) {
                                conditionallyLog(e);
                                showErrorDialog(getProject(), txt("msg.execution.message.CouldNotPerformReloadOperation"), e);
                            }
                        } finally {
                            calculateExecDuration();
                            resultForm.highlightLoading(false);
                            context.reset();
                            executionProcessor.refreshEditorGutter();
                        }
                    });
        });
    }

    public void loadResultSet(DBNResultSet resultSet) throws SQLException {
        StatementExecutionResultForm resultForm = getForm();
        if (isValid(resultForm)) {
            int rowCount = normalizeResultSetFetchBlockSize(Math.max(dataModel == null ? 0 : dataModel.getRowCount() + 1L, DEFAULT_RESULT_SET_FETCH_BLOCK_SIZE));
            dataModel = new ResultSetDataModel<>(resultSet, getConnection(), rowCount);
            resultForm.rebuildForm();
            resultForm.updateVisibleComponents();
        }
    }

    @Nullable
    @Override
    public StatementExecutionResultForm createForm() {
        StatementExecutionResultForm form = new StatementExecutionResultForm(this);
        form.updateVisibleComponents();
        return form;
    }

    public void fetchNextRecords() {
        Project project = getProject();
        Progress.background(project, getConnection(), false,
                txt("prc.execution.title.LoadingData"),
                txt("prc.execution.text.LoadingNextRecordsFor", getExecutionProcessor().getStatementName()),
                progress -> {
                    StatementExecutionResultForm resultForm = getForm();
                    if (isValid(resultForm)) {
                        resultForm.highlightLoading(true);
                        try {
                            if (hasResult() && !dataModel.isResultSetExhausted()) {
                                int fetchBlockSize = getExecutionInput().getResultSetFetchBlockSize();
                                dataModel.fetchNextRecords(fetchBlockSize, false);
                                //tResult.accommodateColumnsSize();
                                if (dataModel.isResultSetExhausted()) {
                                    dataModel.closeResultSet();
                                }
                                resultForm.updateVisibleComponents();
                            }

                        } catch (SQLException e) {
                            conditionallyLog(e);
                            showErrorDialog(project, txt("msg.execution.message.CouldNotPerformOperation"), e);
                        } finally {
                            resultForm.highlightLoading(false);
                        }
                    }
                });
    }

    public ResultSetDataModel<?, ?> getTableModel() {
        return dataModel;
    }

    @Nullable
    public ResultSetTable<?> getResultTable() {
        StatementExecutionResultForm resultForm = getForm();
        return isValid(resultForm) ? resultForm.getResultTable() : null;
    }

    public boolean hasResult() {
        return dataModel != null;
    }

    public void navigateToResult() {
        StatementExecutionResultForm resultForm = getForm();
        if (isValid(resultForm)) {
            resultForm.show();
        }
    }

    @Override
    public boolean isRenameable() {
        return true;
    }

    @Override
    public void disposeInner() {
        dataModel = null;
        super.disposeInner();
    }


    /********************************************************
     *                    Data Provider                     *
     ********************************************************/
    @Nullable
    @Override
    public Object getData(@NotNull String dataId) {
        if (DataKeys.STATEMENT_EXECUTION_CURSOR_RESULT.is(dataId)) return this;
        return null;
    }
}
