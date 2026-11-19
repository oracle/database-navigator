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

import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.common.ui.form.DBNHeaderForm;
import com.dbn.common.ui.list.CheckBoxList;
import com.dbn.generator.code.java.impl.JdbcConnectorCodeGeneratorInput;
import com.dbn.generator.code.java.impl.JdbcConnectorProperty;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;

import static com.dbn.common.text.TextContent.plain;
import static com.dbn.common.ui.form.DBNHintForm.installHintForm;
import static com.dbn.common.ui.util.Accessibility.setAccessibleName;
import static com.dbn.nls.NlsResources.txt;

public class JdbcConnectorPropertiesForm extends DBNFormBase {
    private JPanel mainPanel;
    private JPanel headerPanel;
    private JPanel hintPanel;
    private JPanel authenticationPropertiesPanel;
    private JPanel connectionPropertiesPanel;
    private final CheckBoxList<JdbcConnectorProperty> authenticationPropertiesList = new CheckBoxList<>();
    private final CheckBoxList<JdbcConnectorProperty> connectionPropertiesList = new CheckBoxList<>();

    JdbcConnectorPropertiesForm(JdbcConnectorPropertiesDialog dialog, JdbcConnectorCodeGeneratorInput input) {
        super(dialog);

        DBNHeaderForm headerForm = new DBNHeaderForm(this, input.getDatabaseContext());
        headerPanel.add(headerForm.getComponent(), BorderLayout.CENTER);
        installHintForm(this, plain(txt("msg.codeGenerator.hint.JdbcConnectorPropertySelection")), hintPanel);

        authenticationPropertiesList.setElements(input.getAuthenticationProperties());
        setAccessibleName(authenticationPropertiesList, txt("msg.codeGenerator.title.ConnectionMetadata"));
        authenticationPropertiesPanel.add(authenticationPropertiesList.withSelectorActions(), BorderLayout.CENTER);
        authenticationPropertiesPanel.setVisible(!input.getAuthenticationProperties().isEmpty());

        connectionPropertiesList.setElements(input.getConnectionProperties());
        setAccessibleName(connectionPropertiesList, txt("msg.codeGenerator.title.JdbcProperties"));
        connectionPropertiesPanel.add(connectionPropertiesList.withSelectorActions(), BorderLayout.CENTER);
        connectionPropertiesPanel.setVisible(!input.getConnectionProperties().isEmpty());
    }

    void applySelection() {
        authenticationPropertiesList.applyChanges();
        connectionPropertiesList.applyChanges();
    }

    @Override
    protected @NotNull JComponent getMainComponent() {
        return mainPanel;
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return connectionPropertiesPanel.isVisible() ? connectionPropertiesList : authenticationPropertiesList;
    }
}
