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

package com.dbn.object.comment;

import com.dbn.common.component.ProjectComponentBase;
import com.dbn.common.thread.Background;
import com.dbn.common.util.Dialogs;
import com.dbn.database.interfaces.DatabaseInterfaceInvoker;
import com.dbn.diagnostics.Diagnostics;
import com.dbn.object.DBColumn;
import com.dbn.object.DBDataset;
import com.dbn.object.DBSchema;
import com.dbn.object.common.DBObject;
import com.dbn.object.event.ObjectChangeEvent;
import com.dbn.object.lookup.DBObjectRef;
import com.dbn.object.management.ui.ObjectCommentDialog;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

import static com.dbn.common.Priority.HIGHEST;
import static com.dbn.common.component.Components.projectService;
import static com.dbn.common.dispose.Checks.isNotValid;
import static com.dbn.common.util.Messages.showErrorDialog;
import static com.dbn.database.DatabaseFeature.OBJECT_COMMENT_EDITING;
import static com.dbn.nls.NlsResources.txt;
import static com.dbn.object.common.property.DBObjectProperty.READONLY;
import static com.dbn.object.common.property.DBObjectProperty.SYSTEM_OBJECT;
import static com.dbn.object.event.ObjectChangeAction.COMMENT;

public class DatabaseObjectCommentManager extends ProjectComponentBase {
    public static final String COMPONENT_NAME = "DBNavigator.Project.DatabaseObjectCommentManager";

    private DatabaseObjectCommentManager(Project project) {
        super(project, COMPONENT_NAME);
    }

    public static DatabaseObjectCommentManager getInstance(@NotNull Project project) {
        return projectService(project, DatabaseObjectCommentManager.class);
    }

    public static boolean isSupported(@Nullable DBObject object) {
        if (isNotValid(object)) return false;
        if (!OBJECT_COMMENT_EDITING.isSupported(object)) return false;
        if (object.is(READONLY)) return false;
        if (object.is(SYSTEM_OBJECT)) return false;

        DBSchema schema = object.getSchema();
        return schema != null && !schema.isSystemSchema() && !schema.isPublicSchema();
    }

    public void editComment(@NotNull DBObject object) {
        if (!isSupported(object)) return;

        DBObjectRef<DBObject> objectRef = DBObjectRef.of(object);
        Background.run(() -> {
            DBObject target = objectRef.get();
            if (target == null) return;
            if (!isSupported(target)) return;

            DBSchema schema = target.getSchema();
            if (schema == null) return;

            if (!schema.loadObjectComments()) {
                showErrorDialog(getProject(), txt("msg.objects.title.EditComment"), txt("msg.objects.error.CommentLoadFailed"));
                return;
            }
            String original = target.getComments();
            if (!isSupported(target)) return;

            Dialogs.show(() -> new ObjectCommentDialog(target, original), Dialogs.whenOk(dialog -> {
                String value = dialog.getComment();
                String comment = value.isEmpty() ? null : value;
                if (Objects.equals(original, comment)) return;
                saveComment(objectRef, comment);
            }));
        });
    }

    private void saveComment(DBObjectRef<DBObject> objectRef, @Nullable String comment) {
        Background.run(() -> {
            DBObject object = objectRef.get();
            if (!isSupported(object)) return;

            DBDataset dataset = object instanceof DBColumn column ? column.getDataset() : (DBDataset) object;
            String columnName = object instanceof DBColumn ? object.getName() : null;
            if (dataset == null) return;

            DBSchema schema = dataset.getSchema();
            Project project = getProject();
            try {
                DatabaseInterfaceInvoker.execute(HIGHEST, null, null, project, object.getConnectionId(), schema.getSchemaId(), connection ->
                        object.getConnection().getDataDefinitionInterface().updateComment(dataset.getObjectType().getTypeId(),
                                schema.getName(), dataset.getName(), columnName, comment, connection));
                schema.refreshObjectComments();
                ObjectChangeEvent.notify(COMMENT, object);
            } catch (Exception exception) {
                Diagnostics.conditionallyLog(exception);
                showErrorDialog(project, txt("msg.objects.title.EditComment"), txt("msg.objects.error.CommentSaveFailed"), exception);
            }
        });
    }
}
