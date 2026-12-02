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

import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.common.ui.form.DBNHeaderForm;
import com.dbn.common.ui.misc.DBNPlainTextEditor;
import com.dbn.object.common.DBObject;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;

public class ObjectCommentForm extends DBNFormBase {
    private JPanel mainPanel;
    private JPanel headerPanel;
    private JPanel commentPanel;
    private DBNPlainTextEditor commentEditor;

    ObjectCommentForm(ObjectCommentDialog dialog, DBObject object, @Nullable String original) {
        super(dialog);
        DBNHeaderForm header = new DBNHeaderForm(this, object);
        headerPanel.add(header.getComponent(), BorderLayout.CENTER);
        initCommentEditor(original == null ? "" : original);
    }

    private void initCommentEditor(String text) {
        commentEditor = new DBNPlainTextEditor(this, text);
        commentEditor.getEditor().setEmbeddedIntoDialogWrapper(true);
        commentPanel.add(commentEditor.getComponent(), BorderLayout.CENTER);
    }

    public String getComment() {
        return commentEditor.getText().trim();
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return commentEditor.getEditor().getContentComponent();
    }

    @Override
    public @NotNull JPanel getMainComponent() {
        return mainPanel;
    }

}
