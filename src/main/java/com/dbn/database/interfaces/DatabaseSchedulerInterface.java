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

package com.dbn.database.interfaces;

import com.dbn.connection.jdbc.DBNConnection;
import com.dbn.scheduler.model.ScheduledJobDefinition;
import com.dbn.scheduler.model.SchedulerJobSnapshot;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.util.List;

import static com.dbn.database.interfaces.DatabaseInterfaceType.SCHEDULER;

/**
 * Provides database-specific access to database-side scheduled jobs.
 */
public interface DatabaseSchedulerInterface extends DatabaseInterface {
    @Override
    default DatabaseInterfaceType getInterfaceType() {
        return SCHEDULER;
    }

    void createJob(@NotNull DBNConnection connection, @NotNull String jobName, @NotNull String jobAction) throws SQLException;

    @NotNull
    SchedulerJobSnapshot loadJobSnapshot(@NotNull DBNConnection connection, @NotNull String jobName) throws SQLException;

    void stopJob(@NotNull DBNConnection connection, @NotNull String jobName) throws SQLException;

    void dropJob(@NotNull DBNConnection connection, @NotNull String jobName, boolean force) throws SQLException;

    /** Lists job definitions visible to the current user. */
    @NotNull
    List<ScheduledJobDefinition> loadJobs(@NotNull DBNConnection connection) throws SQLException;

    void createScheduledJob(@NotNull DBNConnection connection, @NotNull String name,
                            @NotNull String action, @Nullable String startTime, @Nullable String repeatInterval) throws SQLException;

    void enableJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException;

    void disableJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException;

    void runJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException;

    void stopScheduledJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException;

    void dropScheduledJob(@NotNull DBNConnection connection, @NotNull String owner, @NotNull String name) throws SQLException;

}
