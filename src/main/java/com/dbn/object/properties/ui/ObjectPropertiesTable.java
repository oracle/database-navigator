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

import com.dbn.common.ui.form.DBNForm;
import com.dbn.common.ui.table.DBNColoredTableCellRenderer;
import com.dbn.common.ui.table.DBNTable;
import com.dbn.common.ui.table.DBNTableModel;
import com.dbn.common.ui.util.Borderless;
import com.dbn.common.ui.util.Cursors;
import com.dbn.common.ui.util.Keyboard.Key;
import com.dbn.common.ui.util.Mouse;
import com.dbn.object.properties.DBObjectCommentProperty;
import com.dbn.object.properties.DBObjectProperty;
import com.intellij.pom.Navigatable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.table.TableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;

import static com.dbn.common.ui.util.Accessibility.setAccessibleName;
import static com.dbn.nls.NlsResources.txt;

public class ObjectPropertiesTable extends DBNTable<DBNTableModel> implements Borderless{
    ObjectPropertiesTable(DBNForm parent, DBNTableModel tableModel) {
        super(parent, tableModel, false);
        setDefaultRenderer(String.class, cellRenderer);
        setDefaultRenderer(DBObjectProperty.class, cellRenderer);
        setCellSelectionEnabled(true);

        addMouseListener(createMouseListener());
        addKeyListener(createKeyListener());
        setProportionalColumnWidth(0, 30);
        setProportionalColumnWidth(1, 70);

        setAccessibleName(this, txt("app.objects.aria.ObjectProperties"));
    }

    private MouseListener createMouseListener() {
        return Mouse.listener().onClick(e -> {
            if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() > 1) {
                navigateInBrowser();
                e.consume();
            }


            if (Mouse.isNavigationEvent(e)) {
                navigateInBrowser();
                e.consume();
            }
        });
    }

    private KeyListener createKeyListener() {
        return new KeyAdapter() {
            @Override
            public void keyTyped(KeyEvent e) {
                if (e.getKeyChar() == Key.ENTER) {
                    navigateInBrowser();
                }
            }
        };
    }


    private void navigateInBrowser() {
        int rowIndex = getSelectedRow();
        int columnIndex = getSelectedColumn();
        if (columnIndex != 1) return;

        DBObjectProperty property = (DBObjectProperty) getModel().getValueAt(rowIndex, 1);
        Navigatable navigatable = property.getNavigatable();
        if (navigatable != null) navigatable.navigate(true);
    }


    @Override
    protected void processMouseMotionEvent(MouseEvent e) {
        if (e.isControlDown() && e.getID() != MouseEvent.MOUSE_DRAGGED && isNavigableCellAtMousePosition()) {
            setCursor(Cursors.handCursor());
        } else {
            super.processMouseMotionEvent(e);
            setCursor(Cursors.defaultCursor());
        }
    }

    private boolean isNavigableCellAtMousePosition() {
        Object value = getValueAtMouseLocation();
        if (value instanceof DBObjectProperty property) {
            return property.getNavigatable() != null;
        }
        return false;
    }

    @Override
    public TableCellRenderer getCellRenderer(int row, int column) {
        if (getValueAt(row, column) instanceof DBObjectCommentProperty) {
            return convertColumnIndexToModel(column) == 0 ? commentLabelRenderer : commentRenderer;
        }
        return super.getCellRenderer(row, column);
    }

    @Override
    public void doLayout() {
        super.doLayout();
        if (commentRenderer == null || getColumnCount() < 2) return;

        int column = convertColumnIndexToView(1);
        if (column < 0) return;
        int width = getColumnModel().getColumn(column).getWidth();
        if (width <= 0) return;

        for (int row = 0; row < getRowCount(); row++) {
            int height = getRowHeight();
            Object value = getValueAt(row, column);
            if (value instanceof DBObjectCommentProperty) {
                Component component = commentRenderer.getTableCellRendererComponent(this, value, false, false, row, column);
                component.setSize(width, Short.MAX_VALUE);
                height = Math.max(height, component.getPreferredSize().height + getRowMargin());
            }
            if (getRowHeight(row) != height) setRowHeight(row, height);
        }
    }

    private final TableCellRenderer commentLabelRenderer = new TableCellRenderer() {
        private final JPanel panel = new JPanel(new BorderLayout());
        private final TableCellRenderer labelRenderer = new DBNColoredTableCellRenderer() {
            @Override
            protected void customizeCellRenderer(DBNTable table, @Nullable Object value, boolean selected, boolean hasFocus, int row, int column) {
                DBObjectProperty property = (DBObjectProperty) value;
                if (property != null) append(property.getName());
            }
        };

        {
            panel.setBorder(JBUI.Borders.emptyTop(2));
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean hasFocus, int row, int column) {
            panel.setBackground(selected ? table.getSelectionBackground() : table.getBackground());
            panel.add(labelRenderer.getTableCellRendererComponent(table, value, selected, hasFocus, row, column), BorderLayout.NORTH);
            return panel;
        }
    };

    private final TableCellRenderer commentRenderer = new TableCellRenderer() {
        private final JTextArea textArea = new JTextArea();

        {
            textArea.setLineWrap(true);
            textArea.setWrapStyleWord(true);
            textArea.setEditable(false);
            textArea.setMargin(JBUI.emptyInsets());
            textArea.setBorder(JBUI.Borders.empty(2, 3));
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean hasFocus, int row, int column) {
            DBObjectCommentProperty property = (DBObjectCommentProperty) value;
            textArea.setText(property.getValue());
            textArea.setFont(table.getFont());
            textArea.setForeground(selected ? table.getSelectionForeground() : table.getForeground());
            textArea.setBackground(selected ? table.getSelectionBackground() : table.getBackground());
            return textArea;
        }
    };

    private final TableCellRenderer cellRenderer = new DBNColoredTableCellRenderer() {
        @Override
        protected void customizeCellRenderer(DBNTable table, @Nullable Object value, boolean selected, boolean hasFocus, int row, int column) {
            DBObjectProperty property = (DBObjectProperty) value;
            if (property == null) return;

            if (column == 0) {
                setIcon(null);
                append(property.getName());
            } else if (column == 1) {
                append(property.getValue());
                setIcon(property.getIcon());
            }
        }
    };
}
