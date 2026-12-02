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

package com.dbn.database.oracle;

import com.dbn.database.common.util.ResultSetListReader;
import com.dbn.scheduler.model.ScheduledJobDefinition;

import java.sql.ResultSet;
import java.sql.SQLException;

public class OracleScheduledJobReader extends ResultSetListReader<ScheduledJobDefinition> {
    public static final OracleScheduledJobReader INSTANCE = new OracleScheduledJobReader();

    private OracleScheduledJobReader() {}

    @Override
    protected ScheduledJobDefinition readRow(ResultSet resultSet) throws SQLException {
        return new ScheduledJobDefinition(
                resultSet.getString("owner"),
                resultSet.getString("job_name"),
                resultSet.getString("enabled"),
                resultSet.getString("state"),
                resultSet.getString("job_action"),
                resultSet.getString("repeat_interval"),
                resultSet.getTimestamp("next_run_date"),
                resultSet.getTimestamp("last_start_date"));
    }
}
