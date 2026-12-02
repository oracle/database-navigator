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

package com.dbn.scheduler.ui;

import com.dbn.common.ui.table.DBNDynamicTableModel;
import com.dbn.scheduler.model.ScheduledJobDefinition;

import java.util.List;

import static com.dbn.nls.NlsResources.txt;

public class SchedulerJobsTableModel extends DBNDynamicTableModel<ScheduledJobDefinition> {
    public SchedulerJobsTableModel() {
        super(ScheduledJobDefinition.class, List.of());

        addColumn(txt("app.scheduler.column.Owner"), d -> d.getOwner());
        addColumn(txt("app.scheduler.column.Name"), d -> d.getName());
        addColumn(txt("app.scheduler.column.Enabled"), d -> d.getEnabled());
        addColumn(txt("app.scheduler.column.State"), d -> d.getState());
        addColumn(txt("app.scheduler.column.Schedule"), d -> d.getRepeatInterval());
        addColumn(txt("app.scheduler.column.NextRun"), d -> d.getNextRun());
        addColumn(txt("app.scheduler.column.LastRun"), d -> d.getLastRun());
    }
}
