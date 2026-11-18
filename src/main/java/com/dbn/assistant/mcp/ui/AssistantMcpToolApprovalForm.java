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

package com.dbn.assistant.mcp.ui;

import com.dbn.assistant.mcp.AssistantMcpToolApprovals;
import com.dbn.assistant.mcp.model.AssistantMcpToolInfo;
import com.dbn.assistant.tool.approval.AssistantToolApprovalStatus;
import com.dbn.assistant.tool.approval.AssistantToolApprovalUtil;
import com.dbn.common.ui.form.DBNFormBase;
import com.dbn.common.ui.info.DBNTextBlock;
import com.dbn.common.ui.misc.DBNToggleButton;
import com.dbn.common.ui.util.Fonts;
import lombok.Getter;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

import static com.dbn.assistant.tool.approval.AssistantToolApprovalStatus.APPROVED;
import static com.dbn.assistant.tool.approval.AssistantToolApprovalStatus.PROMPTED;
import static com.dbn.common.color.Colors.getContextHelpForeground;
import static com.dbn.common.color.Colors.getLabelDisabledForeground;

public class AssistantMcpToolApprovalForm extends DBNFormBase {
    private JPanel mainPanel;
    private JLabel nameLabel;
    private DBNTextBlock descriptionBlock;
    private DBNToggleButton<AssistantToolApprovalStatus> statusToggle;

    private final @Getter AssistantMcpToolInfo toolInfo;

    public AssistantMcpToolApprovalForm(AssistantMcpToolApprovalsForm approvalsForm, AssistantMcpToolInfo toolInfo) {
        super(approvalsForm);
        this.toolInfo = toolInfo;


        initNameLabel();
        initDescriptionPanel();
        initStatusToggle();
    }

    private void initStatusToggle() {
        AssistantToolApprovalUtil.initStatusToggle(statusToggle,
                AssistantToolApprovalStatus.values(),
                () -> getApprovalStatus(),
                s -> setApprovalStatus(s));
    }

    private void initNameLabel() {
        nameLabel.setFont(Fonts.regular(2));
        nameLabel.setText(toolInfo.getName());
    }

    private void initDescriptionPanel() {
        descriptionBlock.setForeground(getContextHelpForeground());
        descriptionBlock.setText(toolInfo.getDescription());
    }

    @Override
    protected JComponent getMainComponent() {
        return mainPanel;
    }

    public AssistantMcpToolApprovals getToolApprovals() {
        AssistantMcpToolApprovalsForm approvalsForm = ensureParentComponent();
        return approvalsForm.getToolApprovals();
    }

    private AssistantToolApprovalStatus getApprovalStatus() {
        AssistantMcpToolApprovalsForm form = ensureParentComponent();
        return getToolApprovals().getStatus(form.getMcpServer(), toolInfo);
    }

    public void setApprovalStatus(AssistantToolApprovalStatus status) {
        AssistantMcpToolApprovals approvals = getToolApprovals();
        AssistantMcpToolApprovalsForm form = ensureParentComponent();
        approvals.setStatus(form.getMcpServer(), toolInfo, status);

        refreshState();
        updateActionToolbars();
    }

    public void refreshState() {
        AssistantToolApprovalStatus categoryStatus = getApprovalStatus();
        statusToggle.setSelectedValue(categoryStatus);

        boolean enabled = categoryStatus.isOneOf(PROMPTED, APPROVED);
        nameLabel.setEnabled(enabled);

        descriptionBlock.setForeground(enabled ?
                getContextHelpForeground() :
                getLabelDisabledForeground());
    }

    public void resetState() {
        AssistantToolApprovalStatus categoryStatus = getApprovalStatus();
        statusToggle.setSelectedValueSilently(categoryStatus);
    }
}
