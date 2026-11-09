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

import com.dbn.common.state.PersistentStateElement;
import com.dbn.telemetry.data.TelemetryConsent;
import com.dbn.telemetry.exceptions.RetryableResponseException;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.concurrent.ThreadLocalRandom;

import static com.dbn.common.options.setting.Settings.longAttribute;
import static com.dbn.common.options.setting.Settings.setLongAttribute;
import static com.dbn.telemetry.TelemetryLimits.MAX_RETRY_DELAY_MILLIS;
import static java.lang.System.currentTimeMillis;

/**
 * Classifies rejected reports and controls retries after submission failures.
 */
final class TelemetryRetryPolicy implements PersistentStateElement {
    private static final long[] RETRY_DELAYS = {
            Duration.ofMinutes(5).toMillis(), Duration.ofMinutes(15).toMillis(),
            Duration.ofHours(1).toMillis(), Duration.ofHours(4).toMillis(),
            MAX_RETRY_DELAY_MILLIS
    };

    private final TelemetryConsent consent;
    private long failures;
    private long retryAfter;

    TelemetryRetryPolicy(@NotNull TelemetryConsent consent) {
        this.consent = consent;
    }

    /**
     * Returns whether the response indicates that retrying the same report will not help.
     */
    static boolean isRejectedReport(int status) {
        return status == 400 || status == 413 || status == 415;
    }

    /**
     * Returns whether the cooldown has elapsed.
     */
    synchronized boolean canRetry() {
        return currentTimeMillis() >= retryAfter;
    }

    /**
     * Records a submission failure using a jittered delay and the server's minimum retry time, if supplied.
     */
    void recordFailure(@NotNull Throwable failure) {
        synchronized (consent) {
            if (!consent.isEnabled()) return;
            updateRetryTime(failure);
        }
    }

    /**
     * Updates the retry state while consent remains enabled.
     */
    private synchronized void updateRetryTime(@NotNull Throwable failure) {
        long now = currentTimeMillis();
        String retryAfterHeader = failure instanceof RetryableResponseException response ? response.getRetryAfter() : null;
        int index = (int) Math.min(failures, RETRY_DELAYS.length - 1);
        long delay = RETRY_DELAYS[index];
        long jitter = delay / 5;
        delay += ThreadLocalRandom.current().nextLong(-jitter, jitter + 1);

        long maxDelay = MAX_RETRY_DELAY_MILLIS;
        long localRetryTime = now + Math.min(delay, maxDelay);
        long serverRetryTime = parseRetryAfter(retryAfterHeader, now);
        retryAfter = Math.max(localRetryTime, serverRetryTime);

        failures = Math.min(failures + 1, RETRY_DELAYS.length - 1);
    }

    /**
     * Parses an HTTP Retry-After delay or date; invalid values impose no additional delay.
     */
    private static long parseRetryAfter(@Nullable String value, long now) {
        if (value == null) return 0;
        value = value.trim();
        try {
            long seconds = Long.parseLong(value);
            if (seconds < 0) return 0;
            if (seconds > (Long.MAX_VALUE - now) / 1000) return Long.MAX_VALUE;
            return now + seconds * 1000;
        } catch (NumberFormatException ignored) {
            try {
                return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
            } catch (DateTimeParseException e) {
                return 0;
            }
        }
    }

    /**
     * Clears the retry history after a successful submission or a change in consent.
     */
    synchronized void reset() {
        failures = 0;
        retryAfter = 0;
    }

    /**
     * Restores the failure count and next retry time from the manager state.
     */
    @Override
    public synchronized void readState(Element element) {
        failures = longAttribute(element, "retry-failures", 0);
        retryAfter = longAttribute(element, "retry-after", 0);
    }

    /**
     * Saves the failure count and next retry time in the manager state.
     */
    @Override
    public synchronized void writeState(Element element) {
        setLongAttribute(element, "retry-failures", failures);
        setLongAttribute(element, "retry-after", retryAfter);
    }
}
