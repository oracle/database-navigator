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

package com.dbn.object.properties.ui;

import com.dbn.browser.DatabaseBrowserManager;
import com.dbn.browser.model.BrowserTreeEventListener;
import com.dbn.common.dispose.Disposer;
import com.dbn.common.environment.EnvironmentType;
import com.dbn.common.environment.options.EnvironmentSettings;
import com.dbn.common.environment.options.EnvironmentVisibilitySettings;
import com.dbn.common.environment.options.listener.EnvironmentManagerListener;
import com.dbn.common.event.ProjectEvents;
import com.dbn.common.icon.Icons;
import com.dbn.common.thread.Background;
import com.dbn.common.thread.PooledThread;
import com.dbn.common.ui.form.DBNForm;
import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.common.ui.util.Cursors;
import com.dbn.common.ui.util.Mouse;
import com.dbn.common.ui.util.UserInterface;
import com.dbn.object.common.DBObject;
import com.dbn.object.event.ObjectChangeListener;
import com.dbn.object.lookup.DBObjectRef;
import com.dbn.object.properties.DBObjectCommentProperty;
import com.dbn.object.properties.DBObjectPropertiesProvider;
import com.dbn.object.properties.DBObjectPropertiesProviderCache;
import com.dbn.object.properties.DBObjectProperty;
import com.dbn.object.properties.LoadedPresentableProperty;
import com.dbn.object.type.DBObjectType;
import com.dbn.common.ui.util.Tooltips;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static com.dbn.common.util.Strings.isEmptyOrSpaces;
import static com.dbn.nls.NlsResources.txt;
import static com.dbn.object.event.ObjectChangeAction.COMMENT;

public class ObjectPropertiesForm extends DBNFormBase {
    private JPanel mainPanel;
    private JLabel objectLabel;
    private JLabel objectTypeLabel;
    private JScrollPane objectPropertiesScrollPane;
    private JPanel closeActionPanel;
    private JPanel headerPanel;
    private JLabel closeLabel;
    private DBObjectRef<?> object;

    private final AtomicReference<PooledThread> refreshHandle = new AtomicReference<>();
    private final AtomicLong selectionVersion = new AtomicLong();
    private final ObjectPropertiesTable objectPropertiesTable;

    public ObjectPropertiesForm(DBNForm parent) {
        super(parent);
        objectPropertiesTable = new ObjectPropertiesTable(this, new ObjectPropertiesTableModel());
        objectPropertiesScrollPane.setViewportView(objectPropertiesTable);
        objectTypeLabel.setText(txt("app.object.label.ObjectProperties"));
        objectLabel.setText(txt("app.object.label.NoObjectSelected"));

        closeLabel.setText("");
        closeLabel.setIcon(Icons.ACTION_CLOSE_SMALL);
        closeLabel.setCursor(Cursors.handCursor());
        closeLabel.addMouseListener(closeMouseListener());
        Tooltips.setToolTipText(closeLabel, txt("app.object.tooltip.HideObjectProperties"));

        Project project = ensureProject();
        ProjectEvents.subscribe(project, this, BrowserTreeEventListener.TOPIC, browserTreeEventListener());
        ProjectEvents.subscribe(project, this, EnvironmentManagerListener.TOPIC, environmentManagerListener());
        ProjectEvents.subscribe(project, this, ObjectChangeListener.TOPIC, objectChangeListener());
    }

    private @NotNull ObjectChangeListener objectChangeListener() {
        return event -> {
            if (!event.matches(COMMENT)) return;

            DBObject changedObject = event.getObject();
            if (changedObject == null) return;

            DBObjectRef<?> changedRef = DBObjectRef.of(changedObject);
            dispatch(() -> {
                if (isDisposed()) return;
                if (!Objects.equals(object, changedRef)) return;
                updateObject(changedObject);
            });
        };
    }

    private MouseListener closeMouseListener() {
        return Mouse.listener().onClick(e -> {
            DatabaseBrowserManager browserManager = DatabaseBrowserManager.getInstance(ensureProject());
            browserManager.showObjectProperties(false);
        });
    }

    @NotNull
    private BrowserTreeEventListener browserTreeEventListener() {
        return new BrowserTreeEventListener() {
            @Override
            public void selectionChanged() {
                Project project = ensureProject();
                DatabaseBrowserManager browserManager = DatabaseBrowserManager.getInstance(project);
                if (!browserManager.getShowObjectProperties().value()) return;

                List<DBObject> selectedObjects = browserManager.getSelectedObjects();
                DBObject selectedObject = selectedObjects.size() == 1 ? selectedObjects.get(0) : null;
                setObject(selectedObject);
            }
        };
    }

    @NotNull
    private EnvironmentManagerListener environmentManagerListener() {
        return new EnvironmentManagerListener() {
            @Override
            public void configurationChanged(Project project) {
                EnvironmentSettings environmentSettings = getEnvironmentSettings(project);
                EnvironmentVisibilitySettings visibilitySettings = environmentSettings.getVisibilitySettings();
                boolean coloredTabs = visibilitySettings.getConnectionTabs().value();

                DBObject object = getObject();
                EnvironmentType environmentType = object == null || !coloredTabs ?
                        EnvironmentType.DEFAULT :
                        object.getEnvironmentType();

                UserInterface.setBackgroundRecursive(headerPanel, environmentType.getColor());
            }
        };
    }

    @NotNull
    @Override
    public JPanel getMainComponent() {
        return mainPanel;
    }

    @Nullable
    public DBObject getObject() {
        return DBObjectRef.get(object);
    }

    public void setObject(@Nullable DBObject object) {
        DBObjectRef<?> objectRef = object == null ? null : DBObjectRef.of(object);
        if (Objects.equals(objectRef, this.object)) return;

        this.object = objectRef;
        updateObject(object);
    }

    private void updateObject(@Nullable DBObject object) {
        long version = selectionVersion.incrementAndGet();
        PooledThread previous = refreshHandle.get();
        if (previous != null) previous.cancel();

        dispatch(() -> {
            if (isDisposed()) return;
            if (version != selectionVersion.get()) return;

            if (object == null) {
                objectTypeLabel.setText(txt("app.object.label.ObjectProperties"));
                objectLabel.setText(txt("app.object.label.NoObjectSelected"));
                objectLabel.setIcon(null);
                UserInterface.setBackgroundRecursive(headerPanel, EnvironmentType.DEFAULT.getColor());
                setProperties(Collections.emptyList());
                return;
            }

            objectLabel.setText(object.getName());
            objectLabel.setIcon(object.getObjectType().getIcon());
            objectTypeLabel.setText(object.getObjectType().getTitleCasedName() + ":");
            UserInterface.setBackgroundRecursive(headerPanel, object.getEnvironmentType().getColor());
            DBObjectPropertiesProvider<DBObject> provider = DBObjectPropertiesProviderCache.get(object.getObjectType());
            setProperties(provider == null ? Collections.emptyList() : provider.getQuickProperties(object));

            Background.run(refreshHandle, () -> {
                List<DBObjectProperty> properties = getObjectProperties(object);
                Icon icon = object.getIcon();
                dispatch(() -> {
                    if (isDisposed()) return;
                    if (version != selectionVersion.get()) return;

                    objectLabel.setIcon(icon);
                    setProperties(properties);
                });
            });
        });
    }

    private void setProperties(List<DBObjectProperty> properties) {
        ObjectPropertiesTableModel tableModel = new ObjectPropertiesTableModel(properties);
        Disposer.register(this, tableModel);
        ObjectPropertiesTableModel oldTableModel = (ObjectPropertiesTableModel) objectPropertiesTable.getModel();
        objectPropertiesTable.setModel(tableModel);
        objectPropertiesTable.adjustColumnWidths();
        objectPropertiesTable.revalidate();
        UserInterface.repaint(mainPanel);
        Disposer.dispose(oldTableModel);
    }

    private List<DBObjectProperty> getObjectProperties(DBObject object) {
        DBObjectType objectType = object.getObjectType();
        DBObjectPropertiesProvider<DBObject> propertiesProvider = DBObjectPropertiesProviderCache.get(objectType);
        if (propertiesProvider == null) return Collections.emptyList();

        List<DBObjectProperty> properties = new ArrayList<>();
        for (DBObjectProperty property : propertiesProvider.getProperties(object)) {
            properties.add(property instanceof DBObjectCommentProperty ? property : new LoadedPresentableProperty(property));
        }
        String comment = object.getComments();
        if (!isEmptyOrSpaces(comment)) {
            properties.add(new DBObjectCommentProperty(comment));
        }
        return properties;
    }
}
