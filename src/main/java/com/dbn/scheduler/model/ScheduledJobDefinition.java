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

package com.dbn.scheduler.model;

import lombok.Getter;
import org.jetbrains.annotations.Nullable;

import java.sql.Timestamp;

/** A database-side job definition and its current scheduling state. */
@Getter
public class ScheduledJobDefinition {
    private final String owner;
    private final String name;
    private final String enabled;
    private final String state;
    private final String action;
    private final String repeatInterval;
    private final Timestamp nextRun;
    private final Timestamp lastRun;

    public ScheduledJobDefinition(String owner, String name, String enabled, String state,
                                  @Nullable String action, @Nullable String repeatInterval,
                                  @Nullable Timestamp nextRun, @Nullable Timestamp lastRun) {
        this.owner = owner;
        this.name = name;
        this.enabled = enabled;
        this.state = state;
        this.action = action;
        this.repeatInterval = repeatInterval;
        this.nextRun = nextRun;
        this.lastRun = lastRun;
    }
}
