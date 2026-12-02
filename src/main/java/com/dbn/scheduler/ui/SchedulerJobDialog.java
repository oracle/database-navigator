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

import com.dbn.common.ui.dialog.DBNDialog;
import com.dbn.common.ui.form.DBNFormBase;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ValidationInfo;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import static com.dbn.nls.NlsResources.txt;

public class SchedulerJobDialog extends DBNDialog<SchedulerJobDialog.JobForm> {
    private String jobName;
    private String jobAction;
    private String repeatInterval;
    private String startTime;
    public SchedulerJobDialog(Project project) {
        super(project, txt("app.scheduler.title.CreateJob"), true);
        setResizable(true);
        setDefaultSize(600, 400);
        init();
    }
    @NotNull @Override protected JobForm createForm() { return new JobForm(this); }
    @Override protected Action[] initializeActions() { return actions(getOKAction(), getCancelAction()); }
    @Nullable @Override protected ValidationInfo doValidate() {
        JobForm form = getForm();
        if (form.name.getText().isBlank()) return new ValidationInfo(txt("msg.scheduler.error.NameRequired"), form.name);
        if (form.action.getText().isBlank()) return new ValidationInfo(txt("msg.scheduler.error.ActionRequired"), form.action);
        String start = form.start.getText().trim();
        if (!start.isEmpty()) {
            try {
                OffsetDateTime parsed = OffsetDateTime.parse(start);
                if (parsed.getNano() != 0 || parsed.getOffset().getTotalSeconds() % 60 != 0) return new ValidationInfo(txt("msg.scheduler.error.StartTime"), form.start);
            } catch (DateTimeParseException e) {
                return new ValidationInfo(txt("msg.scheduler.error.StartTime"), form.start);
            }
        }
        return super.doValidate();
    }
    @Override protected void doOKAction() {
        if (doValidate() != null) return;
        JobForm form = getForm();
        jobName = form.name.getText().trim();
        jobAction = form.action.getText();
        String schedule = form.schedule.getText().trim();
        repeatInterval = schedule.isEmpty() ? null : schedule;
        String start = form.start.getText().trim();
        startTime = start.isEmpty() ? null : OffsetDateTime.parse(start).format(DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ssxxx"));
        super.doOKAction();
    }
    public String getJobName() { return jobName; }
    public String getJobAction() { return jobAction; }
    public String getRepeatInterval() { return repeatInterval; }
    public String getStartTime() { return startTime; }

    public static class JobForm extends DBNFormBase {
        private final JPanel panel = new JPanel(new BorderLayout(0, 8));
        private final JTextField name = new JTextField();
        private final JTextField schedule = new JTextField();
        private final JTextField start = new JTextField();
        private final JTextArea action = new JTextArea(10, 50);
        JobForm(SchedulerJobDialog parent) {
            super(parent);
            JPanel fields = new JPanel(new GridLayout(3, 2, 8, 8));
            fields.add(new JLabel(txt("app.scheduler.label.Name"))); fields.add(name);
            fields.add(new JLabel(txt("app.scheduler.label.StartTime"))); fields.add(start);
            fields.add(new JLabel(txt("app.scheduler.label.RepeatInterval"))); fields.add(schedule);
            panel.add(fields, BorderLayout.NORTH);
            JPanel body = new JPanel(new BorderLayout());
            body.add(new JLabel(txt("app.scheduler.label.Action")), BorderLayout.NORTH);
            body.add(new JScrollPane(action), BorderLayout.CENTER);
            panel.add(body, BorderLayout.CENTER);
            panel.add(new JLabel(txt("app.scheduler.label.CreatedDisabled")), BorderLayout.SOUTH);
        }
        @Override protected JComponent getMainComponent() { return panel; }
    }
}
