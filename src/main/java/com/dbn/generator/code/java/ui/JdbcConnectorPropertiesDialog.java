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

package com.dbn.generator.code.java.ui;

import com.dbn.common.ui.dialog.DBNDialog;
import com.dbn.generator.code.java.impl.JdbcConnectorCodeGeneratorInput;
import org.jetbrains.annotations.NotNull;

import javax.swing.Action;

import static com.dbn.nls.NlsResources.txt;

public class JdbcConnectorPropertiesDialog extends DBNDialog<JdbcConnectorPropertiesForm> {
    private final JdbcConnectorCodeGeneratorInput input;

    public JdbcConnectorPropertiesDialog(JdbcConnectorCodeGeneratorInput input) {
        super(input.getProject(), txt("msg.codeGenerator.title.JdbcConnectorSensitiveValues"), false);
        this.input = input;
        setDefaultSize(550, 450);
        init();
    }

    @Override
    protected @NotNull JdbcConnectorPropertiesForm createForm() {
        return new JdbcConnectorPropertiesForm(this, input);
    }

    @Override
    protected Action[] initializeActions() {
        renameAction(getOKAction(), txt("msg.codeGenerator.button.GenerateCode"));
        return actions(getOKAction(), getCancelAction());
    }

    @Override
    protected void doOKAction() {
        getForm().applySelection();
        super.doOKAction();
    }
}
