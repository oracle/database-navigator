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

package com.dbn.telemetry;

import com.dbn.common.resource.ResourceLimitPolicy;
import lombok.experimental.UtilityClass;

import java.time.Duration;

/**
 * Limits for telemetry collection, storage, and submission.
 */
@UtilityClass
public class TelemetryLimits implements ResourceLimitPolicy {
    public static final long SESSION_INACTIVITY_MILLIS = Duration.ofHours(5).toMillis();
    public static final long CONSENT_PROMPT_COOLDOWN_MILLIS = Duration.ofMinutes(10).toMillis();
    public static final long MAX_PENDING_AGE_MILLIS = Duration.ofDays(30).toMillis();
    public static final int MAX_PENDING_BATCHES = 144;
    public static final int MAX_BATCHES_PER_SEND = 10;
    public static final long MIN_BATCH_SEND_INTERVAL_MILLIS = 250;
    public static final long MAX_BATCH_SEND_INTERVAL_MILLIS = 500;
    public static final long MAX_RETRY_DELAY_MILLIS = Duration.ofDays(1).toMillis();
    public static final int MAX_REPORT_BYTES = 1024 * 1024;
    public static final int TARGET_REPORT_BYTES = 768 * 1024;
    public static final int MAX_ACTIVE_METRICS = 2000;
    public static final int MAX_ERROR_RESPONSE_BYTES = 4096;
    public static final int CONNECT_TIMEOUT_MILLIS = 10_000;
    public static final int READ_TIMEOUT_MILLIS = 20_000;
}
