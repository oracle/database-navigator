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

package com.dbn.telemetry.metrics;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class MetricCollectorObservationTest {
    @Test
    public void recordsObservationsWithoutChangingEarlierSnapshots() {
        MetricKey key = new MetricKey("duration", MetricType.HISTOGRAM, "s", Map.of());
        List<Double> boundaries = List.of(1.0, 2.0);
        MetricCollector collector = new MetricCollector();
        collector.recordObservation(key, boundaries, 1.0);
        HistogramMetric first = (HistogramMetric) collector.snapshot().get(0);
        collector.recordObservation(key, boundaries, 2.0);
        collector.recordObservation(key, boundaries, 3.0);

        HistogramMetric result = (HistogramMetric) collector.snapshot().get(0);
        assertEquals(1, first.getCount());
        assertEquals(List.of(1L, 0L, 0L), first.getBucketCounts());
        assertEquals(3, result.getCount());
        assertEquals(6.0, result.getSum(), 0.0);
        assertEquals(1.0, result.getMin(), 0.0);
        assertEquals(3.0, result.getMax(), 0.0);
        assertEquals(List.of(1L, 1L, 1L), result.getBucketCounts());

        assertThrows(IllegalArgumentException.class,
                () -> collector.recordObservation(key, List.of(1.0, 3.0), 2.0));
        assertEquals(3, ((HistogramMetric) collector.snapshot().get(0)).getCount());
    }
}
