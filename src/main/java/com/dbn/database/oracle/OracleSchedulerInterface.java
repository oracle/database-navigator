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

import com.dbn.connection.Resources;
import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.database.common.DatabaseInterfaceBase;
import com.dbn.database.interfaces.DatabaseInterfaces;
import com.dbn.database.interfaces.DatabaseSchedulerInterface;
import com.dbn.scheduler.model.ScheduledJobDefinition;
import com.dbn.scheduler.model.SchedulerJobSnapshot;
import org.jetbrains.annotations.NotNull;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class OracleSchedulerInterface extends DatabaseInterfaceBase implements DatabaseSchedulerInterface {
    public OracleSchedulerInterface(DatabaseInterfaces provider) {
        super("oracle_scheduler_interface.xml", provider);
    }

    @Override
    public void createJob(@NotNull DBNConnection connection, @NotNull String jobName, @NotNull String jobAction) throws SQLException {
        executeUpdate(connection, "create-job", jobName, jobAction);
    }

    @NotNull
    @Override
    public SchedulerJobSnapshot loadJobSnapshot(@NotNull DBNConnection connection, @NotNull String jobName) throws SQLException {
        ResultSet resultSet = null;
        try {
            resultSet = executeQuery(connection, "load-job-snapshot", jobName);
            if (!resultSet.next()) return SchedulerJobSnapshot.notFound();

            return new SchedulerJobSnapshot(
                    resultSet.getString("state"),
                    resultSet.getString("run_status"),
                    resultSet.getString("error_number"),
                    resultSet.getString("additional_info"));
        } finally {
            Resources.close(resultSet);
        }
    }

    @Override
    public void stopJob(@NotNull DBNConnection connection, @NotNull String jobName) throws SQLException {
        executeUpdate(connection, "stop-job", jobName);
    }

    @Override
    public void dropJob(@NotNull DBNConnection connection, @NotNull String jobName, boolean force) throws SQLException {
        executeUpdate(connection, force ? "force-drop-job" : "drop-job", jobName);
    }

    @NotNull
    @Override
    public List<ScheduledJobDefinition> loadJobs(@NotNull DBNConnection connection) throws SQLException {
        return OracleScheduledJobReader.INSTANCE.consume(() -> executeQuery(connection, "load-jobs"));
    }

    @Override
    public void createScheduledJob(@NotNull DBNConnection connection, @NotNull String name,
                                   @NotNull String action, String startTime, String repeatInterval) throws SQLException {
        executeUpdate(connection, "create-scheduled-job", name, action, startTime, repeatInterval);
    }

    @Override
    public void enableJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException {
        executeUpdate(connection, "enable-scheduled-job", owner, name);
    }

    @Override
    public void disableJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException {
        executeUpdate(connection, "disable-scheduled-job", owner, name);
    }

    @Override
    public void runJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException {
        executeUpdate(connection, "run-scheduled-job", owner, name);
    }

    @Override
    public void stopScheduledJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException {
        executeUpdate(connection, "stop-scheduled-job", owner, name);
    }

    @Override
    public void dropScheduledJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException {
        executeUpdate(connection, "drop-scheduled-job", owner, name);
    }

}
