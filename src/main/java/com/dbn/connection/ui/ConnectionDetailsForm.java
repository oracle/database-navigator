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

package com.dbn.connection.ui;

import com.dbn.common.dispose.DisposableContainers;
import com.dbn.common.event.ProjectEvents;
import com.dbn.common.thread.Dispatch;
import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.common.ui.list.ColoredListCellRenderer;
import com.dbn.common.ui.util.Splitters;
import com.dbn.common.ui.util.UserInterface;
import com.dbn.connection.ConnectionHandler;
import com.dbn.connection.ConnectionId;
import com.dbn.connection.ConnectionManager;
import com.dbn.connection.config.ConnectionConfigListener;
import com.intellij.ui.SimpleTextAttributes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import java.awt.BorderLayout;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static com.dbn.common.ui.util.Borderless.markBorderless;
import static com.dbn.connection.config.ConnectionConfigListener.whenSetupChanged;

/** Common connection selector and lazily created per-connection detail forms. */
public class ConnectionDetailsForm<T extends DBNFormBase> extends DBNFormBase {
    private JPanel mainPanel;
    private JList<ConnectionHandler> connectionsList;
    private JPanel detailsPanel;
    private JSplitPane splitPane;
    private final Predicate<ConnectionHandler> filter;
    private final Function<ConnectionHandler, T> factory;
    private final Consumer<T> onSelected;
    private final Map<ConnectionId, T> forms;

    public ConnectionDetailsForm(DBNFormBase parent, Predicate<ConnectionHandler> filter,
                                 Function<ConnectionHandler, T> factory, Consumer<T> onSelected) {
        super(parent);
        this.filter = filter;
        this.factory = factory;
        this.onSelected = onSelected;
        forms = DisposableContainers.map(this);
        connectionsList.setCellRenderer(new ConnectionListCellRenderer());
        connectionsList.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showDetails(); });
        markBorderless(connectionsList);
        Splitters.setSplitPaneProportion(splitPane, 0.2);
        rebuild();
        ProjectEvents.subscribe(
                ensureProject(), this,
                ConnectionConfigListener.TOPIC,
                whenSetupChanged(() -> Dispatch.run(detailsPanel, this::rebuild)));
    }

    public void select(ConnectionHandler connection) {
        connectionsList.setSelectedValue(connection, true);
    }

    public T ensureDetails(ConnectionHandler connection) {
        return forms.computeIfAbsent(connection.getConnectionId(), id -> factory.apply(connection));
    }

    private void rebuild() {
        ConnectionHandler selected = connectionsList.getSelectedValue();
        DefaultListModel<ConnectionHandler> model = new DefaultListModel<>();
        Set<ConnectionId> connectionIds = new HashSet<>();
        for (ConnectionHandler connection : ConnectionManager.getInstance(ensureProject()).getConnections(filter)) {
            model.addElement(connection);
            connectionIds.add(connection.getConnectionId());
        }
        for (ConnectionId id : new HashSet<>(forms.keySet())) {
            if (!connectionIds.contains(id)) forms.remove(id);
        }
        connectionsList.setModel(model);
        if (selected != null && model.contains(selected)) {
            connectionsList.setSelectedValue(selected, true);

        } else if (!model.isEmpty()) {
            connectionsList.setSelectedIndex(0);
        }
        else showDetails();
    }

    private void showDetails() {
        detailsPanel.removeAll();
        ConnectionHandler connection = connectionsList.getSelectedValue();
        if (connection != null) {
            T form = ensureDetails(connection);
            detailsPanel.add(form.getComponent(), BorderLayout.CENTER);
            onSelected.accept(form);
        }
        UserInterface.repaint(detailsPanel);
    }

    @NotNull
    @Override
    protected JPanel getMainComponent() {
        return mainPanel;
    }

    private static class ConnectionListCellRenderer extends ColoredListCellRenderer<ConnectionHandler> {
        @Override
        protected void customize(@NotNull JList<? extends ConnectionHandler> list, @Nullable ConnectionHandler value,
                                 int index, boolean selected, boolean hasFocus) {
            if (value == null) return;
            setIcon(value.getIcon());
            append(value.getName(), SimpleTextAttributes.REGULAR_ATTRIBUTES);
        }
    }
}
