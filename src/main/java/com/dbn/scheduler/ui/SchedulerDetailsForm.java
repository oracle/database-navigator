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

package com.dbn.scheduler.ui;

import com.dbn.common.Priority;
import com.dbn.common.icon.Icons;
import com.dbn.common.thread.Background;
import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.common.ui.form.DBNHeaderForm;
import com.dbn.common.ui.misc.DBNTableScrollPane;
import com.dbn.common.util.Actions;
import com.dbn.common.util.Messages;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.ConnectionRef;
import com.dbn.database.interfaces.DatabaseInterfaceInvoker;
import com.dbn.database.interfaces.DatabaseSchedulerInterface;
import com.dbn.scheduler.model.ScheduledJobDefinition;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.project.DumbAwareAction;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JSplitPane;
import java.awt.BorderLayout;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Predicate;

import static com.dbn.common.ui.util.Borderless.markBorderless;
import static com.dbn.nls.NlsResources.txt;

public class SchedulerDetailsForm extends DBNFormBase {
    private final JPanel mainPanel = new JPanel(new BorderLayout());
    private final JPanel actionsPanel = new JPanel(new BorderLayout());
    private final ConnectionRef connection;
    private final SchedulerJobsTableModel model = new SchedulerJobsTableModel();
    private final SchedulerJobsTable table;
    private final JTextArea details = new JTextArea();
    private boolean busy;

    public SchedulerDetailsForm(SchedulerForm parent, ConnectionHandler connection) {
        super(parent);
        this.connection = ConnectionRef.of(connection);
        JPanel top = new JPanel(new BorderLayout());
        top.add(new DBNHeaderForm(this, connection).getComponent(), BorderLayout.NORTH);
        top.add(actionsPanel, BorderLayout.SOUTH);
        mainPanel.add(top, BorderLayout.NORTH);
        table = new SchedulerJobsTable(this, model);
        markBorderless(table);
        DBNTableScrollPane tableScroll = new DBNTableScrollPane();
        tableScroll.setViewportView(table);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableScroll, new JScrollPane(details));
        split.setResizeWeight(0.75);
        mainPanel.add(split, BorderLayout.CENTER);
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showDetails(); });
        actionsPanel.add(Actions.createActionToolbar(actionsPanel, true,
                action(txt("app.scheduler.action.Refresh"), Icons.ACTION_REFRESH, job -> true, this::refresh),
                action(txt("app.scheduler.action.Create"), Icons.ACTION_ADD, job -> true, this::createJob),
                action(txt("app.scheduler.action.Enable"), Icons.ACTION_RESUME, job -> job != null && !"TRUE".equalsIgnoreCase(job.getEnabled()), () -> operate(Operation.ENABLE)),
                action(txt("app.scheduler.action.Disable"), Icons.ACTION_STOP, job -> job != null && "TRUE".equalsIgnoreCase(job.getEnabled()), () -> operate(Operation.DISABLE)),
                action(txt("app.scheduler.action.Run"), Icons.ACTION_EXECUTE, job -> job != null, () -> operate(Operation.RUN)),
                action(txt("app.scheduler.action.Stop"), Icons.ACTION_STOP, job -> job != null && "RUNNING".equalsIgnoreCase(job.getState()), () -> operate(Operation.STOP)),
                action(txt("app.scheduler.action.Delete"), Icons.ACTION_DELETE, job -> job != null, this::deleteJob)
        ).getComponent(), BorderLayout.CENTER);
        whenFirstShown(this::refresh);
    }

    private AnAction action(String text, Icon icon, Predicate<ScheduledJobDefinition> enabled, Runnable runnable) {
        return new DumbAwareAction(text, text, icon) {
            @NotNull @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
            @Override public void actionPerformed(@NotNull AnActionEvent e) { runnable.run(); }
            @Override public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(!busy && enabled.test(table.getSelectedJob()));
            }
        };
    }

    private void showDetails() {
        ScheduledJobDefinition job = table.getSelectedJob();
        if (job == null) { details.setText(""); return; }
        details.setText(txt("app.scheduler.label.ScheduleDetails", job.getRepeatInterval() == null ? "" : job.getRepeatInterval())
                + "\n\n" + txt("app.scheduler.label.ActionDetails", job.getAction() == null ? "" : job.getAction()));
        details.setCaretPosition(0);
    }

    private void refresh() {
        if (busy) return;
        busy = true;
        table.setLoading(true);
        Background.run(() -> {
            try {
                ConnectionHandler c = ConnectionRef.ensure(connection);
                List<ScheduledJobDefinition> jobs = DatabaseInterfaceInvoker.load(Priority.LOW, ensureProject(), c.getConnectionId(),
                        db -> c.getSchedulerInterface().loadJobs(db));
                if (!isDisposed()) dispatch(() -> {
                    if (isDisposed()) return;
                    ScheduledJobDefinition selected = table.getSelectedJob();
                    model.setData(jobs);
                    if (selected != null) {
                        for (int i = 0; i < jobs.size(); i++) {
                            ScheduledJobDefinition job = jobs.get(i);
                            if (job.getOwner().equals(selected.getOwner()) && job.getName().equals(selected.getName())) {
                                int row = table.convertRowIndexToView(i);
                                if (row >= 0) table.setRowSelectionInterval(row, row);
                                break;
                            }
                        }
                    }
                    showDetails();
                });
            } catch (Exception e) {
                if (!isDisposed()) dispatch(() -> { if (!isDisposed()) Messages.showErrorDialog(getProject(), txt("msg.scheduler.error.LoadJobs"), e); });
            } finally {
                if (!isDisposed()) dispatch(() -> { if (!isDisposed()) { busy = false; table.setLoading(false); } });
            }
        });
    }

    private void createJob() {
        SchedulerJobDialog dialog = new SchedulerJobDialog(ensureProject());
        if (!dialog.showAndGet()) return;
        String name = dialog.getJobName();
        String action = dialog.getJobAction();
        String schedule = dialog.getRepeatInterval();
        String start = dialog.getStartTime();
        execute((db, scheduler) -> scheduler.createScheduledJob(db, name, action, start, schedule));
    }

    private void deleteJob() {
        ScheduledJobDefinition job = table.getSelectedJob();
        if (job == null) return;
        int result = Messages.showConfirmationDialog(getProject(), txt("msg.scheduler.title.DeleteJob"),
                txt("msg.scheduler.question.DeleteJob", job.getOwner(), job.getName()), Messages.OPTIONS_YES_NO, 1);
        if (result == 0) execute((db, scheduler) -> scheduler.dropScheduledJob(db, job.getOwner(), job.getName()));
    }

    private enum Operation { ENABLE, DISABLE, RUN, STOP }
    private void operate(Operation operation) {
        ScheduledJobDefinition job = table.getSelectedJob();
        if (job == null) return;
        execute((db, scheduler) -> {
            switch (operation) {
                case ENABLE -> scheduler.enableJob(db, job.getOwner(), job.getName());
                case DISABLE -> scheduler.disableJob(db, job.getOwner(), job.getName());
                case RUN -> scheduler.runJob(db, job.getOwner(), job.getName());
                case STOP -> scheduler.stopScheduledJob(db, job.getOwner(), job.getName());
            }
        });
    }

    @FunctionalInterface private interface SchedulerOperation {
        void execute(com.dbn.connection.jdbc.DBNConnection db, DatabaseSchedulerInterface scheduler) throws SQLException;
    }
    private void execute(SchedulerOperation operation) {
        if (busy) return;
        busy = true;
        table.setLoading(true);
        Background.run(() -> {
            try {
                ConnectionHandler c = ConnectionRef.ensure(connection);
                DatabaseInterfaceInvoker.execute(Priority.HIGH, ensureProject(), c.getConnectionId(),
                        db -> operation.execute(db, c.getSchedulerInterface()));
                if (!isDisposed()) dispatch(() -> { if (!isDisposed()) { busy = false; table.setLoading(false); refresh(); } });
            } catch (Exception e) {
                if (!isDisposed()) dispatch(() -> { if (!isDisposed()) {
                    busy = false; table.setLoading(false);
                    Messages.showErrorDialog(getProject(), txt("msg.scheduler.error.OperationFailed"), e);
                } });
            }
        });
    }
    @Override protected JComponent getMainComponent() { return mainPanel; }
}
