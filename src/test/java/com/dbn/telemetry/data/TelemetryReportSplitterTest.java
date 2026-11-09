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

import com.dbn.telemetry.metrics.CounterMetric;
import com.dbn.telemetry.metrics.MetricKey;
import com.dbn.telemetry.metrics.MetricType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jdom.Element;
import org.junit.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.dbn.telemetry.TelemetryLimits.MAX_ACTIVE_METRICS;
import static com.dbn.telemetry.TelemetryLimits.MAX_REPORT_BYTES;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TelemetryReportSplitterTest {
    @Test
    public void preservesMetricsAndReportIdsAcrossStateReload() throws Exception {
        long now = System.currentTimeMillis();
        TelemetryBatchCache cache = new TelemetryBatchCache();
        cache.recordInteraction(now, () -> metadata(now));
        for (int i = 0; i < MAX_ACTIVE_METRICS; i++) {
            MetricKey key = new MetricKey("dbn.feature.usage", MetricType.SUM, "{invocation}",
                    Map.of("feature", i + "x".repeat(450)));
            cache.record(CounterMetric.increment(key), now + 1, () -> metadata(now + 1));
        }

        List<TelemetryReport> reports = cache.pendingReports();
        assertTrue(reports.size() > 1);
        assertEquals(MAX_ACTIVE_METRICS, reports.stream().mapToInt(report -> report.metrics().items().size()).sum());
        assertEquals(reports.size(), reports.stream().map(TelemetryReport::batchId).distinct().count());
        ObjectMapper mapper = new ObjectMapper();
        for (TelemetryReport report : reports) {
            assertTrue(mapper.writeValueAsBytes(report).length <= MAX_REPORT_BYTES);
        }

        Element state = new Element("state");
        cache.writeState(state);
        TelemetryBatchCache restored = new TelemetryBatchCache();
        restored.readState(state);
        assertEquals(reports.stream().map(TelemetryReport::batchId).toList(),
                restored.pendingReports().stream().map(TelemetryReport::batchId).toList());
        assertEquals(MAX_ACTIVE_METRICS, restored.pendingReports().stream()
                .mapToInt(report -> report.metrics().items().size()).sum());
    }

    private static Map<String, Object> metadata(long startedAt) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("batch_id", UUID.randomUUID().toString());
        metadata.put("client_id", UUID.randomUUID().toString());
        metadata.put("plugin_version", "test");
        metadata.put("metrics_version", "1");
        metadata.put("period_start", Instant.ofEpochMilli(startedAt).toString());
        metadata.put("period_end", null);
        return metadata;
    }
}
