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

package com.dbn.diagnostics.ui;

import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.connection.ui.ConnectionDetailsForm;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import javax.swing.JPanel;
import java.awt.BorderLayout;

public class ConnectionDiagnosticsForm extends DBNFormBase {
    private final JPanel mainPanel = new JPanel(new BorderLayout());
    private int tabSelectionIndex;

    public ConnectionDiagnosticsForm(@NotNull Project project) {
        super(null, project);
        ConnectionDetailsForm<ConnectionDiagnosticsDetailsForm> details = new ConnectionDetailsForm<>(this,
                c -> true, c -> new ConnectionDiagnosticsDetailsForm(this, c), f -> f.selectTab(tabSelectionIndex));
        mainPanel.add(details.getComponent(), BorderLayout.CENTER);
    }

    public void setTabSelectionIndex(int tabSelectionIndex) { this.tabSelectionIndex = tabSelectionIndex; }

    @NotNull @Override
    public JPanel getMainComponent() { return mainPanel; }
}
