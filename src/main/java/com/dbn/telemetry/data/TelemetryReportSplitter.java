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

package com.dbn.telemetry.data;

import com.dbn.telemetry.metrics.Metric;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.dbn.diagnostics.Diagnostics.conditionallyLog;
import static com.dbn.telemetry.TelemetryLimits.MAX_REPORT_BYTES;
import static com.dbn.telemetry.TelemetryLimits.TARGET_REPORT_BYTES;

/**
 * Splits a closed collection window into independently retryable reports.
 */
@UtilityClass
final class TelemetryReportSplitter {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    static List<TelemetryBatch> split(TelemetryBatch batch) {
        List<Metric> metrics = batch.snapshot();
        if (metrics.isEmpty()) return List.of(batch.reportPart(List.of(), batch.getBatchId()));

        List<TelemetryBatch> reports = new ArrayList<>();
        List<Metric> current = new ArrayList<>();
        int envelopeSize;
        try {
            envelopeSize = OBJECT_MAPPER.writeValueAsBytes(batch.reportPart(List.of(), batch.getBatchId()).report()).length;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Telemetry report metadata could not be serialized", e);
        }

        long estimatedSize = envelopeSize;
        for (Metric metric : metrics) {
            int metricSize;
            try {
                metricSize = OBJECT_MAPPER.writerFor(Metric.class).writeValueAsBytes(metric).length;
            } catch (JsonProcessingException e) {
                conditionallyLog(e);
                continue;
            }

            if (!current.isEmpty() && estimatedSize + metricSize + 1 > TARGET_REPORT_BYTES) {
                addReports(batch, current, reports);
                current = new ArrayList<>();
                estimatedSize = envelopeSize;
            }
            estimatedSize += metricSize + (current.isEmpty() ? 0 : 1);
            current.add(metric);
        }
        if (!current.isEmpty()) addReports(batch, current, reports);
        return reports;
    }

    /**
     * Verifies actual serialized sizes, splitting again if the estimate was too small.
     */
    private static void addReports(TelemetryBatch source, List<Metric> metrics, List<TelemetryBatch> reports) {
        try {
            String id = reportId(source, metrics);
            TelemetryBatch part = source.reportPart(metrics, id);
            if (OBJECT_MAPPER.writeValueAsBytes(part.report()).length <= MAX_REPORT_BYTES) {
                reports.add(part);
                return;
            }
        } catch (JsonProcessingException e) {
            conditionallyLog(e);
            if (metrics.size() == 1) return;
        }

        if (metrics.size() == 1) {
            conditionallyLog(new IOException("Telemetry metric exceeds the maximum report size"));
            return;
        }
        int middle = metrics.size() / 2;
        addReports(source, metrics.subList(0, middle), reports);
        addReports(source, metrics.subList(middle, metrics.size()), reports);
    }

    /**
     * Derives a version 5 UUID from the source batch and the serialized metrics.
     * Report timestamps are excluded so restoring an identical snapshot yields the same ID.
     */
    private static String reportId(TelemetryBatch source, List<Metric> metrics) throws JsonProcessingException {
        UUID namespace = UUID.fromString(source.getBatchId());
        byte[] namespaceBytes = ByteBuffer.allocate(16)
                .putLong(namespace.getMostSignificantBits())
                .putLong(namespace.getLeastSignificantBits())
                .array();
        byte[] metricBytes = OBJECT_MAPPER.writeValueAsBytes(new TelemetryReport(Map.of(), metrics));
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is not available", e);
        }
        digest.update(namespaceBytes);
        byte[] hash = digest.digest(metricBytes);
        hash[6] = (byte) ((hash[6] & 0x0f) | 0x50);
        hash[8] = (byte) ((hash[8] & 0x3f) | 0x80);
        ByteBuffer bytes = ByteBuffer.wrap(hash);
        return new UUID(bytes.getLong(), bytes.getLong()).toString();
    }
}
