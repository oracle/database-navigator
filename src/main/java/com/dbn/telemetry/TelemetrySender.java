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

import com.dbn.DatabaseNavigator;
import com.dbn.telemetry.data.TelemetryConsent;
import com.dbn.telemetry.data.TelemetryReport;
import com.dbn.telemetry.exceptions.RejectedReportException;
import com.dbn.telemetry.exceptions.RetryableResponseException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.util.io.HttpRequests;
import org.jetbrains.annotations.NonNls;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.dbn.telemetry.TelemetryLimits.CONNECT_TIMEOUT_MILLIS;
import static com.dbn.telemetry.TelemetryLimits.MAX_ERROR_RESPONSE_BYTES;
import static com.dbn.telemetry.TelemetryLimits.MAX_REPORT_BYTES;
import static com.dbn.telemetry.TelemetryLimits.READ_TIMEOUT_MILLIS;
import static com.dbn.telemetry.TelemetryRetryPolicy.isRejectedReport;
import static java.net.HttpURLConnection.HTTP_MULT_CHOICE;
import static java.net.HttpURLConnection.HTTP_OK;

/**
 * Builds telemetry report metadata and submits closed reports to the gateway.
 */
final class TelemetrySender {
    @NonNls private static final String ENDPOINT = "https://dwz5kzmzlwcwcxq7clhtrcxwkm.apigateway.eu-zurich-1.oci.customer-oci.com/telemetry/v1/batches";
    private static final String METRICS_VERSION = "1";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final TelemetryConsent consent;

    TelemetrySender(TelemetryConsent consent) {
        this.consent = consent;
    }

    /** Sends a closed batch; its identifier and contents remain unchanged across retries. */
    int submitReport(TelemetryReport report) throws IOException {
        assertCollectionEnabled("Telemetry consent is not active");

        byte[] payload;
        try {
            payload = OBJECT_MAPPER.writeValueAsBytes(report);
        } catch (JsonProcessingException e) {
            throw new RejectedReportException("Telemetry report could not be serialized", e);
        }
        if (payload.length > MAX_REPORT_BYTES) {
            throw new RejectedReportException("Telemetry report exceeds the 1 MiB gateway limit");
        }

        return HttpRequests.post(ENDPOINT, HttpRequests.JSON_CONTENT_TYPE)
                .connectTimeout(CONNECT_TIMEOUT_MILLIS)
                .readTimeout(READ_TIMEOUT_MILLIS)
                .accept("application/json")
                .tuner(connection -> connection.setUseCaches(false))
                .connect(request -> submitReport(request, payload));
    }

    private int submitReport(HttpRequests.Request request, byte[] payload) throws IOException {
        assertCollectionEnabled("Telemetry consent was withdrawn");

        request.write(payload);
        HttpURLConnection connection = (HttpURLConnection) request.getConnection();
        int status = connection.getResponseCode();
        if (status < HTTP_OK || status >= HTTP_MULT_CHOICE) {
            String message = createErrorMessage(connection, status);
            if (isRejectedReport(status)) throw new RejectedReportException(message);
            if (status == 429 || status == 503) {
                throw new RetryableResponseException(message, connection.getHeaderField("Retry-After"));
            }
            throw new IOException(message);
        }
        request.getInputStream().transferTo(OutputStream.nullOutputStream());
        return status;
    }

    private void assertCollectionEnabled(@NonNls String message) throws IOException {
        if (!consent.isEnabled()) throw new IOException(message);
    }

    static Map<String, Object> createReport(long startedAt) {
        DatabaseNavigator databaseNavigator = DatabaseNavigator.getInstance();

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("batch_id", UUID.randomUUID().toString());
        report.put("client_id", toStandardUuid(databaseNavigator.getClientId()));
        report.put("plugin_version", databaseNavigator.getPluginVersion());
        report.put("ide_version", ApplicationInfo.getInstance().getFullVersion());
        report.put("java_version", System.getProperty("java.version"));
        report.put("metrics_version", METRICS_VERSION);
        report.put("period_start", Instant.ofEpochMilli(startedAt).toString());
        report.put("period_end", null);
        return report;
    }

    private static String toStandardUuid(String clientId) {
        if (clientId != null && clientId.matches("(?i)[0-9a-f]{32}")) {
            return clientId.substring(0, 8) + "-" +
                    clientId.substring(8, 12) + "-" +
                    clientId.substring(12, 16) + "-" +
                    clientId.substring(16, 20) + "-" +
                    clientId.substring(20);
        }
        return clientId;
    }

    private static String createErrorMessage(HttpURLConnection connection, int status) throws IOException {
        String message = "Telemetry gateway returned HTTP " + status;
        InputStream errorStream = connection.getErrorStream();
        if (errorStream == null) return message;

        try (errorStream) {
            byte[] errorBytes = errorStream.readNBytes(MAX_ERROR_RESPONSE_BYTES);
            String errorContent = new String(errorBytes, StandardCharsets.UTF_8).trim();
            if (!errorContent.isEmpty()) {
                message += ": " + errorContent;
            }
        }
        return message;
    }

}
