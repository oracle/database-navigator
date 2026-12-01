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

package com.dbn.object.action;

import com.dbn.common.icon.Icons;
import com.dbn.common.thread.Background;
import com.dbn.common.util.Dialogs;
import com.dbn.database.interfaces.DatabaseInterfaceInvoker;
import com.dbn.diagnostics.Diagnostics;
import com.dbn.object.DBColumn;
import com.dbn.object.DBDataset;
import com.dbn.object.DBSchema;
import com.dbn.object.common.DBObject;
import com.dbn.object.lookup.DBObjectRef;
import com.dbn.object.management.ui.ObjectCommentDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

import static com.dbn.common.Priority.HIGHEST;
import static com.dbn.common.dispose.Checks.isNotValid;
import static com.dbn.common.util.Messages.showErrorDialog;
import static com.dbn.database.DatabaseFeature.OBJECT_DESCRIPTION_EDITING;
import static com.dbn.nls.NlsResources.txt;
import static com.dbn.object.common.property.DBObjectProperty.READONLY;
import static com.dbn.object.common.property.DBObjectProperty.SYSTEM_OBJECT;

public class ObjectEditCommentAction extends AnObjectAction<DBObject> {
    public ObjectEditCommentAction(DBObject object) {
        super(object);
    }

    public static boolean isSupported(@Nullable DBObject object) {
        if (isNotValid(object)) return false;
        if (!OBJECT_DESCRIPTION_EDITING.isSupported(object)) return false;
        if (object.is(READONLY) || object.is(SYSTEM_OBJECT)) return false;
        DBSchema schema = object.getSchema();
        return schema != null && !schema.isSystemSchema() && !schema.isPublicSchema();
    }

    @Override
    protected void update(@NotNull AnActionEvent e, @NotNull Presentation presentation, @NotNull Project project, @Nullable DBObject object) {
        presentation.setVisible(isSupported(object));
        presentation.setText(txt("app.objects.action.EditComment"));
        presentation.setIcon(Icons.OBJECT_EDIT_COMMENT);
    }

    @Override
    protected void actionPerformed(@NotNull AnActionEvent e, @NotNull Project project, @NotNull DBObject object) {
        if (!isSupported(object)) return;
        DBObjectRef<DBObject> objectRef = DBObjectRef.of(object);
        Background.run(() -> {
            DBObject target = objectRef.get();
            if (!isSupported(target)) return;
            if (!target.getSchema().loadObjectDescriptions()) {
                showErrorDialog(project, txt("msg.objects.title.EditComment"), txt("msg.objects.error.CommentLoadFailed"));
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

    private static void saveComment(DBObjectRef<DBObject> objectRef, @Nullable String comment) {
        Background.run(() -> {
            DBObject object = objectRef.get();
            if (!isSupported(object)) return;
            DBDataset dataset = object instanceof DBColumn column ? column.getDataset() : (DBDataset) object;
            String columnName = object instanceof DBColumn ? object.getName() : null;
            DBSchema schema = dataset.getSchema();
            Project project = object.getProject();
            try {
                DatabaseInterfaceInvoker.execute(HIGHEST, null, null, project, object.getConnectionId(), schema.getSchemaId(), connection ->
                        object.getConnection().getDataDefinitionInterface().updateComment(dataset.getObjectType().getTypeId(),
                                schema.getName(), dataset.getName(), columnName, comment, connection));
                schema.refreshObjectComments();
            } catch (Exception exception) {
                Diagnostics.conditionallyLog(exception);
                showErrorDialog(project, txt("msg.objects.title.EditComment"), txt("msg.objects.error.CommentSaveFailed"), exception);
            }
        });
    }
}
