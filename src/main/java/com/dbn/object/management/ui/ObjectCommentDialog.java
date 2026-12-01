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

package com.dbn.object.management.ui;

import com.dbn.common.ui.dialog.DBNDialog;
import com.dbn.object.common.DBObject;
import com.dbn.object.lookup.DBObjectRef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Action;

import static com.dbn.nls.NlsResources.txt;

public class ObjectCommentDialog extends DBNDialog<ObjectCommentForm> {
    private final DBObjectRef<DBObject> object;
    private final String original;
    private String comment;

    public ObjectCommentDialog(DBObject object, @Nullable String original) {
        super(object.getProject(), txt("msg.objects.title.EditComment"), true);
        this.object = DBObjectRef.of(object);
        this.original = original;
        setModal(true);
        setResizable(true);
        init();
    }

    @Override
    protected @NotNull ObjectCommentForm createForm() {
        return new ObjectCommentForm(this, object.ensure(), original);
    }

    @Override
    protected @NotNull Action[] initializeActions() {
        renameAction(getOKAction(), txt("msg.shared.button.Save"));
        return actions(getOKAction(), getCancelAction());
    }

    @Override
    protected void doOKAction() {
        comment = getForm().getComment();
        super.doOKAction();
    }

    public String getComment() {
        return comment;
    }

}
