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

import com.dbn.common.state.PersistentStateElement;
import com.dbn.telemetry.metrics.Metric;
import com.dbn.telemetry.metrics.MetricCollector;
import com.dbn.telemetry.metrics.MetricKey;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.SneakyThrows;
import org.jdom.Element;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.dbn.common.options.setting.Settings.booleanAttribute;
import static com.dbn.common.options.setting.Settings.longAttribute;
import static com.dbn.common.options.setting.Settings.setBooleanAttribute;
import static com.dbn.common.options.setting.Settings.setLongAttribute;

/** A complete collection window, retained until its report has been accepted. */
@Getter
@Setter
@NoArgsConstructor
public final class TelemetryBatch implements PersistentStateElement {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private long startedAt;
    private long lastInteractionAt;
    private long endedAt;
    private final Map<String, Object> metadata = new LinkedHashMap<>();
    private MetricCollector metrics = new MetricCollector();
    private boolean closed;
    private boolean prepared;

    public TelemetryBatch(long startedAt, Map<String, Object> metadata) {
        this.startedAt = startedAt;
        this.metadata.putAll(metadata);
    }

    public String getBatchId() {
        return (String) metadata.get("batch_id");
    }

    public void close(long endedAt) {
        this.closed = true;
        this.endedAt = endedAt;
        this.metadata.put("period_end", Instant.ofEpochMilli(endedAt).toString());
    }

    public void record(Metric metric) {
        metrics.record(metric);
    }

    public void recordObservation(MetricKey key, List<Double> boundaries, double value) {
        metrics.recordObservation(key, boundaries, value);
    }

    public int metricCount() {
        return metrics.size();
    }

    /**
     * Creates a closed report with the same interval and a distinct report identifier.
     */
    TelemetryBatch reportPart(List<Metric> items, String batchId) {
        TelemetryBatch part = new TelemetryBatch(startedAt, metadata);
        part.metadata.put("batch_id", batchId);
        part.lastInteractionAt = lastInteractionAt;
        part.endedAt = endedAt;
        part.closed = true;
        part.prepared = true;
        part.metrics.recordAll(items);
        return part;
    }

    public List<Metric> snapshot() {
        return metrics.snapshot();
    }

    public TelemetryReport report() {
        return new TelemetryReport(metadata, metrics.snapshot());
    }

    /**
     * Captures batch metadata while retaining the thread-safe collector for later serialization.
     */
    TelemetryBatch stateSnapshot() {
        TelemetryBatch snapshot = new TelemetryBatch(startedAt, metadata);
        snapshot.lastInteractionAt = lastInteractionAt;
        snapshot.endedAt = endedAt;
        snapshot.closed = closed;
        snapshot.prepared = prepared;
        snapshot.metrics = metrics;
        return snapshot;
    }

    @Override
    @SneakyThrows
    public void writeState(Element element) {
        setLongAttribute(element, "started-at", startedAt);
        setLongAttribute(element, "last-interaction-at", lastInteractionAt);
        setLongAttribute(element, "ended-at", endedAt);
        setBooleanAttribute(element, "closed", closed);
        setBooleanAttribute(element, "prepared", prepared);
        element.setText(OBJECT_MAPPER.writeValueAsString(report()));
    }

    @Override
    @SneakyThrows
    public void readState(Element element) {
        long restoredStart = longAttribute(element, "started-at", startedAt);
        long restoredInteraction = longAttribute(element, "last-interaction-at", 0);
        long restoredEnd = longAttribute(element, "ended-at", restoredStart);
        boolean restoredClosed = booleanAttribute(element, "closed", closed);
        boolean restoredPrepared = booleanAttribute(element, "prepared", restoredClosed);
        TelemetryReport report = OBJECT_MAPPER.readValue(element.getText(), TelemetryReport.class);
        MetricCollector restoredMetrics = new MetricCollector();
        restoredMetrics.recordAll(report.metrics().items());
        startedAt = restoredStart;
        lastInteractionAt = restoredInteraction;
        endedAt = restoredEnd;
        closed = restoredClosed;
        prepared = restoredPrepared;
        metadata.clear();
        metadata.putAll(report.metadata());
        metrics = restoredMetrics;
    }

}
