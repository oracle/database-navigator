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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class TelemetryReportSplitterTest {
    @Test
    public void derivesStableIdsFromBatchAndMetrics() {
        long now = System.currentTimeMillis();
        Map<String, Object> metadata = metadata(now);
        MetricKey key = new MetricKey("dbn.feature.usage", MetricType.SUM, "{invocation}",
                Map.of("feature", "database_browser"));

        TelemetryBatch first = new TelemetryBatch(now, metadata);
        first.record(CounterMetric.increment(key, 5));
        first.close(now + 1);
        TelemetryBatch restored = new TelemetryBatch(now, metadata);
        restored.record(CounterMetric.increment(key, 5));
        restored.close(now + 1000);
        TelemetryBatch changed = new TelemetryBatch(now, metadata);
        changed.record(CounterMetric.increment(key, 6));
        changed.close(now + 1);

        String firstId = TelemetryReportSplitter.split(first).get(0).getBatchId();
        assertEquals(5, UUID.fromString(firstId).version());
        assertEquals(firstId, TelemetryReportSplitter.split(restored).get(0).getBatchId());
        assertNotEquals(firstId, TelemetryReportSplitter.split(changed).get(0).getBatchId());
    }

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

        assertEquals(1, cache.pendingReports().size());
        cache.preparePendingReports();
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

        TelemetryBatchStateSnapshot snapshot = cache.stateSnapshot();
        assertTrue(cache.isCurrent(snapshot));
        cache.clear();
        assertFalse(cache.isCurrent(snapshot));
    }

    @Test
    public void invalidatesStateSnapshotWhenBatchIsClosedPreparedOrAcknowledged() {
        long now = System.currentTimeMillis();
        TelemetryBatchCache cache = new TelemetryBatchCache();
        MetricKey key = new MetricKey("dbn.feature.usage", MetricType.SUM, "{invocation}",
                Map.of("feature", "database_browser"));
        cache.recordInteraction(now, () -> metadata(now));
        cache.record(CounterMetric.increment(key), now, () -> metadata(now));

        TelemetryBatchStateSnapshot open = cache.stateSnapshot();
        cache.record(CounterMetric.increment(key), now + 1, () -> metadata(now));
        assertTrue(cache.isCurrent(open));
        cache.closeActiveBatch(now + 2);
        assertFalse(cache.isCurrent(open));

        TelemetryBatchStateSnapshot closed = cache.stateSnapshot();
        cache.preparePendingReports();
        assertFalse(cache.isCurrent(closed));

        TelemetryBatchStateSnapshot prepared = cache.stateSnapshot();
        String reportId = cache.nextPendingReport().batchId();
        cache.acknowledge(reportId);
        assertFalse(cache.isCurrent(prepared));
        assertTrue(cache.pendingReports().isEmpty());
    }

    @Test
    public void restoringAnOlderOpenBatchCanResendPreviouslySubmittedMetrics() {
        long now = System.currentTimeMillis();
        MetricKey key = new MetricKey("dbn.feature.usage", MetricType.SUM, "{invocation}",
                Map.of("feature", "database_browser"));
        TelemetryBatchCache cache = new TelemetryBatchCache();
        cache.recordInteraction(now, () -> metadata(now));
        cache.record(CounterMetric.increment(key, 5), now, () -> metadata(now));

        Element savedState = new Element("state");
        cache.writeState(savedState);

        cache.closeActiveBatch(now + 1);
        cache.preparePendingReports();
        TelemetryReport submitted = cache.nextPendingReport();
        cache.acknowledge(submitted.batchId());

        TelemetryBatchCache restored = new TelemetryBatchCache();
        restored.readState(savedState);
        restored.record(CounterMetric.increment(key, 2), now + 2, () -> metadata(now + 2));
        restored.closeActiveBatch(now + 3);
        restored.preparePendingReports();
        TelemetryReport resubmitted = restored.nextPendingReport();

        assertEquals(5, ((CounterMetric) submitted.metrics().items().get(0)).getSum());
        assertEquals(7, ((CounterMetric) resubmitted.metrics().items().get(0)).getSum());
        assertNotEquals(submitted.batchId(), resubmitted.batchId());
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
