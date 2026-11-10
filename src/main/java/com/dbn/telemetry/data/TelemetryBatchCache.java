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
import com.dbn.telemetry.metrics.MetricKey;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static com.dbn.telemetry.TelemetryLimits.SESSION_INACTIVITY_MILLIS;
import static com.dbn.telemetry.TelemetryLimits.MAX_PENDING_AGE_MILLIS;
import static com.dbn.telemetry.TelemetryLimits.MAX_PENDING_BATCHES;
import static com.dbn.telemetry.TelemetryLimits.MAX_ACTIVE_METRICS;
import static java.lang.System.currentTimeMillis;

/** Keeps complete collection windows together, including pending and in-flight batches. */
public final class TelemetryBatchCache implements PersistentStateElement {
    private final List<TelemetryBatch> batches = new ArrayList<>();
    // Invalidate in-progress persistence when batch lifecycle or queue membership changes.
    private long stateVersion;

    public synchronized void record(@NotNull Metric metric, long now, @NotNull Supplier<Map<String, Object>> metadata) {
        TelemetryBatch active = activeBatch(now, metadata);
        active.record(metric);
        cutIfFull(active, now, metadata);
    }

    public synchronized void recordObservation(@NotNull MetricKey key, @NotNull List<Double> boundaries, double value,
                                               long now, @NotNull Supplier<Map<String, Object>> metadata) {
        TelemetryBatch active = activeBatch(now, metadata);
        active.recordObservation(key, boundaries, value);
        cutIfFull(active, now, metadata);
    }

    private @NotNull TelemetryBatch activeBatch(long now, @NotNull Supplier<Map<String, Object>> metadata) {
        TelemetryBatch active = batches.isEmpty() ? null : batches.get(batches.size() - 1);
        if (active == null || active.isClosed()) {
            active = new TelemetryBatch(now, metadata.get());
            batches.add(active);
            stateVersion++;
        }
        return active;
    }

    private void cutIfFull(@NotNull TelemetryBatch active, long now, @NotNull Supplier<Map<String, Object>> metadata) {
        if (active.metricCount() >= MAX_ACTIVE_METRICS) {
            long lastInteractionAt = active.getLastInteractionAt();
            closeBatch(active, now);
            TelemetryBatch next = new TelemetryBatch(now, metadata.get());
            next.setLastInteractionAt(lastInteractionAt);
            batches.add(next);
            stateVersion++;
        }
    }

    /**
     * Starts a new session after a sufficiently long gap between user interactions.
     */
    public synchronized void recordInteraction(long now, @NotNull Supplier<Map<String, Object>> metadata) {
        TelemetryBatch active = batches.isEmpty() ? null : batches.get(batches.size() - 1);
        if (active != null && !active.isClosed() && active.getLastInteractionAt() > 0 &&
                now - active.getLastInteractionAt() > SESSION_INACTIVITY_MILLIS) {
            closeBatch(active, now);
            active = null;
        }
        if (active == null || active.isClosed()) {
            active = new TelemetryBatch(now, metadata.get());
            batches.add(active);
            stateVersion++;
        }
        active.setLastInteractionAt(now);
    }

    public synchronized List<TelemetryReport> pendingReports() {
        prunePending(currentTimeMillis());
        return batches.stream().filter(batch -> batch.isClosed()).map(TelemetryBatch::report).toList();
    }

    /**
     * Prepares closed batches outside the cache lock. Call from a background thread.
     */
    public void preparePendingReports() {
        while (true) {
            TelemetryBatch batch;
            synchronized (this) {
                prunePending(currentTimeMillis());
                batch = batches.stream().filter(item -> item.isClosed() && !item.isPrepared()).findFirst().orElse(null);
            }
            if (batch == null) return;

            List<TelemetryBatch> reports = TelemetryReportSplitter.split(batch);
            synchronized (this) {
                int index = batches.indexOf(batch);
                if (index < 0) continue;
                batches.remove(index);
                batches.addAll(index, reports);
                stateVersion++;
                prunePending(currentTimeMillis());
            }
        }
    }

    /**
     * Snapshots the oldest prepared report without holding the cache lock.
     */
    public @Nullable TelemetryReport nextPendingReport() {
        TelemetryBatch batch;
        synchronized (this) {
            prunePending(currentTimeMillis());
            batch = batches.stream().filter(item -> item.isClosed() && item.isPrepared()).findFirst().orElse(null);
        }
        return batch == null ? null : batch.report();
    }

    public synchronized void closeActiveBatch(long endedAt) {
        if (batches.isEmpty()) return;
        TelemetryBatch active = batches.get(batches.size() - 1);
        if (!active.isClosed()) closeBatch(active, endedAt);
    }

    public synchronized boolean hasPendingReports() {
        for (TelemetryBatch batch : batches) {
            if (batch.isClosed()) return true;
        }
        return false;
    }

    public synchronized void acknowledge(String batchId) {
        if (batches.removeIf(batch -> batch.isClosed() && batchId.equals(batch.getBatchId()))) stateVersion++;
    }

    public synchronized void clear() {
        batches.clear();
        stateVersion++;
    }

    public synchronized List<Metric> snapshot() {
        return batches.stream().flatMap(batch -> batch.snapshot().stream()).toList();
    }

    @Override
    public void writeState(Element state) {
        while (true) {
            TelemetryBatchStateSnapshot snapshot = stateSnapshot();
            Element captured = new Element("telemetry-cache");
            snapshot.writeState(captured);
            synchronized (this) {
                if (!isCurrent(snapshot)) continue;
                state.addContent(captured.removeContent());
                return;
            }
        }
    }

    /**
     * Captures queue membership and metadata without serializing metrics under the cache lock.
     */
    public synchronized TelemetryBatchStateSnapshot stateSnapshot() {
        prunePending(currentTimeMillis());
        List<TelemetryBatch> snapshot = new ArrayList<>(batches.size());
        for (TelemetryBatch batch : batches) snapshot.add(batch.stateSnapshot());
        return new TelemetryBatchStateSnapshot(stateVersion, snapshot);
    }

    public synchronized boolean isCurrent(TelemetryBatchStateSnapshot snapshot) {
        return stateVersion == snapshot.getStateVersion();
    }

    @Override
    public synchronized void readState(Element state) {
        List<TelemetryBatch> restored = new ArrayList<>();
        for (Element element : state.getChildren("batch")) {
            TelemetryBatch batch = new TelemetryBatch();
            batch.readState(element);
            restored.add(batch);
        }
        batches.clear();
        batches.addAll(restored);
        stateVersion++;
        prunePending(currentTimeMillis());
    }

    /**
     * Removes expired and excess closed batches, leaving the active batch intact.
     */
    private void prunePending(long now) {
        if (batches.removeIf(batch -> batch.isClosed() && now - batch.getEndedAt() >= MAX_PENDING_AGE_MILLIS)) {
            stateVersion++;
        }

        int pendingCount = (int) batches.stream().filter(TelemetryBatch::isClosed).count();
        Iterator<TelemetryBatch> iterator = batches.iterator();
        while (pendingCount > MAX_PENDING_BATCHES && iterator.hasNext()) {
            if (iterator.next().isClosed()) {
                iterator.remove();
                stateVersion++;
                pendingCount--;
            }
        }
    }

    /**
     * Closes the active batch without preparing reports on the caller's thread.
     */
    private void closeBatch(TelemetryBatch active, long endedAt) {
        active.close(Math.max(endedAt, active.getStartedAt() + 1));
        stateVersion++;
        prunePending(endedAt);
    }
}
