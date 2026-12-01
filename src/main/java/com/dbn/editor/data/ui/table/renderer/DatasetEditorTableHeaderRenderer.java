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

package com.dbn.editor.data.ui.table.renderer;

import com.dbn.common.color.Colors;
import com.dbn.common.icon.Icons;
import com.dbn.common.ui.table.DBNTableHeaderRenderer;
import com.dbn.common.ui.util.Borders;
import com.dbn.common.ui.util.Cursors;
import com.dbn.common.util.Strings;
import com.dbn.data.grid.options.DataGridSettings;
import com.dbn.data.sorting.SortDirection;
import com.dbn.data.sorting.SortingInstruction;
import com.dbn.data.sorting.SortingState;
import com.dbn.editor.data.model.DatasetEditorModel;
import com.dbn.object.DBColumn;
import com.dbn.object.DBDataset;
import com.dbn.common.ui.util.Tooltips;
import org.jetbrains.annotations.NonNls;

import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.UIManager;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;

import static com.dbn.common.dispose.Failsafe.guarded;
import static com.dbn.common.ui.util.Tooltips.escapeHtml;
import static com.dbn.common.ui.util.Tooltips.setHtmlToolTipText;
import static com.intellij.openapi.util.text.StringUtil.escapeXmlEntities;
import static com.intellij.ui.ColorUtil.toHex;

public class DatasetEditorTableHeaderRenderer extends DBNTableHeaderRenderer {
    private static final int COMMENT_TOOLTIP_WIDTH = 400;

    private JPanel mainPanel;
    private JLabel nameLabel;
    private JLabel sortingLabel;

    public DatasetEditorTableHeaderRenderer() {
        mainPanel.setOpaque(true);
        mainPanel.setBackground(Colors.getPanelBackground());
        mainPanel.setBorder(Borders.tableBorder(0, 0, 0, 1));
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int rowIndex, int columnIndex) {
        return guarded(mainPanel, () -> {
            DatasetEditorModel model = (DatasetEditorModel) table.getModel();
            sortingLabel.setText(null);
            int width = 0;
            String columnName = value.toString();
            SortingState sortingState = model.getSortingState();
            SortingInstruction sortingInstruction = sortingState.getSortingInstruction(columnName);

            if (sortingInstruction != null) {
                Icon icon = sortingInstruction.getDirection() == SortDirection.ASCENDING ?
                        Icons.DATA_EDITOR_SORT_ASC :
                        Icons.DATA_EDITOR_SORT_DESC;
                sortingLabel.setIcon(icon);
                width += icon.getIconWidth();
                if (sortingState.size() > 1) {
                    sortingLabel.setText(Integer.toString(sortingInstruction.getIndex()));
                }
            } else {
                sortingLabel.setIcon(null);
            }

            nameLabel.setText(columnName);
            DBDataset dataset = model.getDataset();
            DBColumn column = dataset.getColumn(columnName);
            if (column != null) {
                boolean primaryKey = column.isPrimaryKey();
                boolean foreignKey = column.isForeignKey();
                Icon icon = null;
                if (primaryKey && foreignKey) {
                    icon = Icons.DBO_LABEL_PK_FK;
                } else if (primaryKey) {
                    icon = Icons.DBO_LABEL_PK;
                } else if (foreignKey) {
                    icon = Icons.DBO_LABEL_FK;
                }
                nameLabel.setIcon(icon);
                if (icon != null) {
                    width += icon.getIconWidth();
                }
            }
            nameLabel.setForeground(Colors.getLabelForeground());

            FontMetrics fontMetrics = getFontMetrics();
            width += fontMetrics.stringWidth(columnName) + 20;
            int height = fontMetrics.getHeight() + 6;
            mainPanel.setPreferredSize(new Dimension(width, height));
            mainPanel.setCursor(Cursors.handCursor());
            updateTooltip(column);
            return mainPanel;
        });
    }

    @Override
    protected JLabel getNameLabel() {
        return nameLabel;
    }

    private void updateTooltip(DBColumn column) {
        if (column != null) {
            DataGridSettings dataGridSettings = DataGridSettings.getInstance(column.getProject());
            if (dataGridSettings.getGeneralSettings().isColumnTooltipEnabled()) {
                String toolTipText = "<b>" + escapeHtml(column.getName()) + "</b><br>" +
                        escapeHtml(column.getDataType().getQualifiedName());

                @NonNls
                StringBuilder attributes  = new StringBuilder();
                if (column.isPrimaryKey()) attributes.append("PK");
                if (column.isForeignKey()) attributes.append(" FK");
                if (!column.isPrimaryKey() && !column.isNullable()) attributes.append(" not null");

                if (!attributes.isEmpty()) {
                    toolTipText += "<br>" + attributes + "";
                }

                String comments = column.getComments();
                if (!Strings.isEmptyOrSpaces(comments)) {
                    String text = escapeXmlEntities(comments).replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br>");
                    FontMetrics metrics = mainPanel.getFontMetrics(UIManager.getFont("ToolTip.font"));
                    boolean wrap = comments.lines().anyMatch(line -> metrics.stringWidth(line) > COMMENT_TOOLTIP_WIDTH);
                    String commentHtml = "<font color='#" + toHex(Colors.getContextHelpForeground()) + "'>" + text + "</font>";
                    if (wrap) {
                        commentHtml = "<table width='" + COMMENT_TOOLTIP_WIDTH + "' cellspacing='0' cellpadding='0'><tr><td>" + commentHtml + "</td></tr></table>";
                    }
                    toolTipText += "<br><br>" + commentHtml;
                }

                setHtmlToolTipText(mainPanel, toolTipText);
            } else {
                Tooltips.setToolTipText(mainPanel, null);
            }
        } else {
            Tooltips.setToolTipText(mainPanel, null);
        }
    }
}
