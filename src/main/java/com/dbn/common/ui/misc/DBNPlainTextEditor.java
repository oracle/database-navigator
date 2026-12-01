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

package com.dbn.common.ui.misc;

import com.dbn.common.dispose.StatefulDisposableBase;
import com.dbn.common.ui.form.DBNForm;
import com.dbn.common.util.Documents;
import com.dbn.common.util.Editors;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.SpellCheckingEditorCustomizationProvider;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileTypes.PlainTextLanguage;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.ui.EditorCustomization;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;

import static com.dbn.language.common.psi.PsiUtil.getFileManager;

/** A plain-text editor with soft wrapping and IDE spellchecking. */
@Getter
public class DBNPlainTextEditor extends StatefulDisposableBase {
    private final EditorEx editor;

    public DBNPlainTextEditor(@NotNull DBNForm parent, @NotNull String text) {
        super(parent);
        Project project = parent.ensureProject();
        PlainTextLanguage language = PlainTextLanguage.INSTANCE;
        VirtualFile file = new LightVirtualFile("text.txt", language, text);
        FileViewProvider viewProvider = getFileManager(project).createFileViewProvider(file, true);
        PsiFile psiFile = viewProvider.getPsi(language);
        Document document = Documents.ensureDocument(psiFile);

        editor = Editors.createEditor(document, project, file, file.getFileType());
        editor.getContentComponent().setFocusTraversalKeysEnabled(false);
        EditorSettings settings = editor.getSettings();
        settings.setUseSoftWraps(true);
        settings.setLineMarkerAreaShown(false);
        settings.setFoldingOutlineShown(false);
        settings.setLineNumbersShown(false);
        settings.setRightMarginShown(false);
        settings.setCaretRowShown(false);
        settings.setAdditionalLinesCount(2);

        EditorCustomization spellchecking = SpellCheckingEditorCustomizationProvider.getInstance().getEnabledCustomization();
        if (spellchecking != null) spellchecking.customize(editor);
        Editors.updateEditorScrollPane(editor);
    }

    public JComponent getComponent() {
        return editor.getComponent();
    }

    public String getText() {
        return editor.getDocument().getText();
    }

    @Override
    public void disposeInner() {
        Editors.releaseEditor(editor);
    }
}
