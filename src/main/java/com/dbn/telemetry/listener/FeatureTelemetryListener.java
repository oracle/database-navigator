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

package com.dbn.telemetry.listener;

import com.dbn.code.common.intention.EditorIntentionActionEvent;
import com.dbn.code.common.intention.EditorIntentionActionListener;
import com.dbn.common.action.ActionFeatures;
import com.dbn.options.general.WorkspaceFeature;
import com.dbn.telemetry.TelemetryManager;
import com.dbn.telemetry.TelemetryType;
import com.dbn.telemetry.metrics.CounterMetric;
import com.dbn.telemetry.metrics.MetricKey;
import com.dbn.telemetry.metrics.MetricType;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import static com.dbn.diagnostics.Diagnostics.conditionallyLog;
import static com.dbn.telemetry.ActionTelemetry.isTelemetryEnabled;
import static com.dbn.telemetry.ActionTelemetry.isTraceableAction;

/**
 * Counts entries through feature-tagged actions and intentions. Counts express usage, not successful completion
 * or distinct users; reports can be grouped by client ID to evaluate adoption.
 */
@NonNls
public final class FeatureTelemetryListener extends TelemetryListener implements AnActionListener, EditorIntentionActionListener {
    private static final Map<WorkspaceFeature, CounterMetric> FEATURE_INCREMENTS = createFeatureIncrements();

    private static @NotNull Map<WorkspaceFeature, CounterMetric> createFeatureIncrements() {
        Map<WorkspaceFeature, CounterMetric> increments = new EnumMap<>(WorkspaceFeature.class);
        for (WorkspaceFeature feature : WorkspaceFeature.values()) {
            MetricKey key = new MetricKey(
                    TelemetryType.FEATURE_USAGE.getMetricName(),
                    MetricType.SUM,
                    "{invocation}",
                    Map.of("feature", feature.name().toLowerCase(Locale.ROOT)));
            increments.put(feature, CounterMetric.increment(key));
        }
        return Map.copyOf(increments);
    }

    @Override
    protected @NotNull TelemetryType getTelemetryType() {
        return TelemetryType.FEATURE_USAGE;
    }

    @Override
    public void beforeActionPerformed(@NotNull AnAction action, @NotNull AnActionEvent event) {
        if (!isTraceableAction(action)) return;
        if (!isCollectionEnabled()) return;
        if (isTelemetryEnabled(action, event)) recordUsage(action.getClass());
    }

    @Override
    public void beforeIntentionInvoked(@NotNull EditorIntentionActionEvent event) {
        if (!isCollectionEnabled()) return;
        recordUsage(event.getAction().getClass());
    }

    private void recordUsage(@NotNull Class<?> actionClass) {
        try {
            TelemetryManager manager = TelemetryManager.getInstance();
            if (!manager.isCollectionEnabled()) return;

            WorkspaceFeature feature = ActionFeatures.getFeature(actionClass);
            if (feature == null) return;

            manager.recordMetric(FEATURE_INCREMENTS.get(feature));
        } catch (RuntimeException exception) {
            // Optional telemetry must not prevent feature use.
            conditionallyLog(exception);
        }
    }
}
