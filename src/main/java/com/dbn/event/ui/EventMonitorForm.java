/*
 * Copyright 2025 Oracle and/or its affiliates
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

package com.dbn.event.ui;

import com.dbn.common.event.ProjectEvents;
import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.ConnectionId;
import com.dbn.connection.DatabaseType;
import com.dbn.connection.ui.ConnectionDetailsForm;
import com.dbn.event.notification.ui.EventNotificationsForm;
import com.dbn.event.registration.EventRegistrationListener;
import com.dbn.object.DBTable;
import com.dbn.object.event.ObjectChangeAction;
import com.intellij.openapi.project.Project;
import lombok.Setter;
import org.jetbrains.annotations.NotNull;

import javax.swing.JPanel;
import java.awt.BorderLayout;

public class EventMonitorForm extends DBNFormBase {
    private final JPanel mainPanel = new JPanel(new BorderLayout());
    @Setter private int tabSelectionIndex;
    private final ConnectionDetailsForm<EventMonitorDetailsForm> details;

    public EventMonitorForm(@NotNull Project project) {
        super(null, project);
        details = new ConnectionDetailsForm<>(this,
                c -> c.getDatabaseType() == DatabaseType.ORACLE,
                c -> new EventMonitorDetailsForm(this, c), f -> f.selectTab(tabSelectionIndex));
        mainPanel.add(details.getComponent());
        ProjectEvents.subscribe(project, this, EventRegistrationListener.TOPIC, createEventRegistrationListener());
    }

    private EventRegistrationListener createEventRegistrationListener() {
        return event -> {
            if (event.getAction() != ObjectChangeAction.CREATE) return;

            ConnectionHandler connection = ConnectionHandler.get(event.getConnectionId());
            if (connection == null) return;

            dispatch(() -> {
                tabSelectionIndex = 0;
                details.select(connection);
            });
        };
    }

    public void selectContent(ConnectionId connectionId, int index) {
        if (connectionId == null || index < 0) return;

        ConnectionHandler connection = ConnectionHandler.get(connectionId);
        if (connection == null) return;

        details.select(connection);
        details.ensureDetails(connection).selectTab(index);
    }

    public void showTableNotifications(DBTable table) {
        selectContent(table.getConnectionId(), 1);
        ConnectionHandler connection = ConnectionHandler.get(table.getConnectionId());
        if (connection == null) return;

        EventNotificationsForm notifications = details.ensureDetails(connection).getNotificationsForm();
        notifications.applyTableFilter(table);
    }

    @NotNull @Override
    public JPanel getMainComponent() { return mainPanel; }
}
