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

package com.dbn.scheduler;

import com.dbn.common.dispose.Disposer;
import com.dbn.common.ui.window.DBNToolWindowFactory;
import com.dbn.scheduler.ui.SchedulerForm;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.content.Content;
import org.jetbrains.annotations.NotNull;

import static com.dbn.common.icon.Icons.WINDOW_DATABASE_SCHEDULER;
import static com.dbn.nls.NlsResources.txt;

public class DatabaseSchedulerToolWindowFactory extends DBNToolWindowFactory {
    @Override protected void initialize(@NotNull ToolWindow toolWindow) {
        toolWindow.setTitle(txt("app.scheduler.title.ToolWindow"));
        toolWindow.setStripeTitle(txt("app.scheduler.title.ToolWindow"));
        toolWindow.setIcon(WINDOW_DATABASE_SCHEDULER.get());
    }
    @Override protected void createContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        SchedulerForm form = new SchedulerForm(project);
        Content content = toolWindow.getContentManager().getFactory().createContent(form.getComponent(), null, false);
        toolWindow.getContentManager().addContent(content);
        Disposer.register(content, form);
    }
}
