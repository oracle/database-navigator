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

import com.dbn.common.color.Colors;
import com.dbn.common.component.ApplicationComponentBase;
import com.dbn.common.component.PersistentState;
import com.dbn.common.dispose.Checks;
import com.dbn.common.dispose.Disposer;
import com.dbn.common.icon.Icons;
import com.dbn.common.project.Projects;
import com.dbn.common.text.TextContent;
import com.dbn.common.text.TextResources;
import com.dbn.common.thread.Dispatch;
import com.dbn.common.thread.Progress;
import com.dbn.common.thread.Threads;
import com.dbn.common.ui.messages.DBNMessageDialog;
import com.dbn.common.util.Dialogs;
import com.dbn.common.util.Modality;
import com.dbn.telemetry.data.TelemetryBatchCache;
import com.dbn.telemetry.data.TelemetryBatchStateSnapshot;
import com.dbn.telemetry.data.TelemetryConsent;
import com.dbn.telemetry.data.TelemetryReport;
import com.dbn.telemetry.exceptions.RejectedReportException;
import com.dbn.telemetry.metrics.Metric;
import com.dbn.telemetry.metrics.MetricKey;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jdom.Element;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.dbn.common.component.Components.applicationService;
import static com.dbn.common.util.Messages.options;
import static com.dbn.common.util.Numbers.randomLong;
import static com.dbn.diagnostics.Diagnostics.conditionallyLog;
import static com.dbn.nls.NlsResources.txt;
import static com.dbn.telemetry.TelemetryLimits.MAX_BATCHES_PER_SEND;
import static com.dbn.telemetry.TelemetryLimits.MAX_BATCH_SEND_INTERVAL_MILLIS;
import static com.dbn.telemetry.TelemetryLimits.MIN_BATCH_SEND_INTERVAL_MILLIS;
import static com.dbn.telemetry.TelemetrySender.createReport;
import static com.intellij.openapi.util.text.StringUtil.escapeXmlEntities;
import static java.lang.System.currentTimeMillis;

/**
 * Persists interaction-driven telemetry batches and submits closed windows in the background.
 */
@State(name = TelemetryManager.COMPONENT_NAME,
        storages = @Storage(value = "dbn-telemetry.xml", roamingType = RoamingType.DISABLED))
public class TelemetryManager extends ApplicationComponentBase implements PersistentState {
    public static final String COMPONENT_NAME = "DBNavigator.Application.TelemetryManager";

    private final TelemetryBatchCache telemetryCache = new TelemetryBatchCache();
    private final AtomicBoolean sending = new AtomicBoolean();
    private final TelemetryConsent telemetryConsent = new TelemetryConsent();
    private final TelemetrySender telemetrySender = new TelemetrySender(telemetryConsent);
    private final TelemetryRetryPolicy retryPolicy = new TelemetryRetryPolicy(telemetryConsent);

    private TelemetryManager() {
        super(COMPONENT_NAME);
    }

    public static TelemetryManager getInstance() {
        return applicationService(TelemetryManager.class);
    }

    public boolean isCollectionEnabled() {
        return telemetryConsent.isEnabled();
    }

    public void setCollectionEnabled(boolean enabled) {
        synchronized (telemetryConsent) {
            if (telemetryConsent.setEnabled(enabled)) {
                telemetryCache.clear();
                retryPolicy.reset();
            }
        }
    }

    public void showCollectionDetails(@NotNull Disposable parent, @NotNull JComponent anchor) {
        JBLabel label = new JBLabel(collectionDetails("width: 560px"));
        label.setForeground(Colors.getLabelForeground());
        label.setVerticalAlignment(SwingConstants.TOP);
        label.setBorder(JBUI.Borders.empty(12));
        Dimension initialSize = label.getPreferredSize();
        label.setAllowAutoWrapping(true);
        label.setCopyable(true);
        label.setVerticalTextPosition(SwingConstants.TOP);
        label.setText(collectionDetails(""));
        JPanel contentPanel = new JPanel(new BorderLayout());
        contentPanel.add(label, BorderLayout.CENTER);
        contentPanel.setPreferredSize(initialSize);
        JBPopup popup = JBPopupFactory.getInstance()
                .createComponentPopupBuilder(contentPanel, null)
                .setRequestFocus(true)
                .setResizable(true)
                .setMovable(true)
                .createPopup();
        Disposer.register(parent, popup);
        popup.showUnderneathOf(anchor);
    }

    private static String collectionDetails(@NonNls String bodyStyle) {
        String template = TextResources.getLocalizable(TelemetryManager.class, "telemetry_collection_details.html.ft");
        TextContent content = TextContent.html(template);
        content.initField("BODY_STYLE", bodyStyle);
        content.initField("CONTENT", escapeXmlEntities(txt("msg.telemetry.text.CollectionDetails")).replace("\n", "<br>"));
        return content.rebuild();
    }

    /** Requests a sharing choice across all open projects. */
    public void requestConsent(@NotNull Project project) {
        synchronized (telemetryConsent) {
            if (!telemetryConsent.needsDecision()) return;
        }
        if (!telemetryConsent.beginPrompt()) return;

        Dispatch.run(Modality.nonModal(), () -> {
            try {
                if (Checks.isNotValid(project)) return;
                synchronized (telemetryConsent) {
                    if (!telemetryConsent.needsDecision()) return;
                }
                String summary = txt("msg.telemetry.text.HelpUsImproveSummary");
                // DBNMessageForm expands the text after the first paragraph break following this marker.
                int marker = summary.lastIndexOf("\n\n") + 2;
                String message = summary.substring(0, marker) + "\u2063" + summary.substring(marker) +
                        "\n\n" + txt("msg.telemetry.text.CollectionDetails");
                int choice = Dialogs.prompt(() -> new DBNMessageDialog(project, Icons.DIALOG_INFORMATION,
                        txt("msg.telemetry.title.HelpUsImprove"), message,
                        options(
                                txt("msg.telemetry.button.Allow"),
                                txt("msg.telemetry.button.Later"),
                                txt("msg.telemetry.button.Decline")),
                        0, null));
                synchronized (telemetryConsent) {
                    if (telemetryConsent.needsDecision()) {
                        if (choice == 0) setCollectionEnabled(true);
                        else if (choice == 2) setCollectionEnabled(false);
                        else telemetryConsent.deferDecision();
                    }
                }
            } finally {
                telemetryConsent.endPrompt();
            }
        });
    }

    /** Records a metric without treating background work as user activity. */
    public void recordMetric(@NotNull Metric metric) {
        synchronized (telemetryConsent) {
            if (!isCollectionEnabled()) return;

            long now = currentTimeMillis();
            telemetryCache.record(metric, now, () -> createReport(now));
        }
    }

    /** Records a duration observation without treating background work as user activity. */
    public void recordDuration(@NotNull MetricKey key, @NotNull List<Double> boundaries, double seconds) {
        synchronized (telemetryConsent) {
            if (!isCollectionEnabled()) return;
            long now = currentTimeMillis();
            telemetryCache.recordObservation(key, boundaries, seconds, now, () -> createReport(now));
        }
    }

    /** Starts a new session after inactivity and attempts to send closed batches. */
    public void recordInteraction() {
        synchronized (telemetryConsent) {
            if (!isCollectionEnabled()) return;
            long now = currentTimeMillis();
            telemetryCache.recordInteraction(now, () -> createReport(now));
        }
        sendPendingBatches();
    }

    public @NotNull List<Metric> getCollectedMetricsSnapshot() {
        return telemetryCache.snapshot();
    }

    /** Explicitly closes the current window and submits pending reports regardless of age. */
    public void flushAndReport() {
        synchronized (telemetryConsent) {
            if (!isCollectionEnabled()) return;
            telemetryCache.closeActiveBatch(currentTimeMillis());
        }
        sendPendingBatches();
    }

    private void sendPendingBatches() {
        if (!isCollectionEnabled()) return;
        if (sending.get()) return;
        if (!telemetryCache.hasPendingReports()) return;
        if (!retryPolicy.canRetry()) return;

        boolean acquired = false;
        try {
            Project project = Projects.getDefaultProject();
            if (Checks.isNotValid(project)) return;
            if (!sending.compareAndSet(false, true)) return;

            if (!retryPolicy.canRetry()) {
                sending.set(false);
                return;
            }

            acquired = true;
            Progress.background(project, null, false,
                    txt("prc.telemetry.title.SendingTelemetry"),
                    txt("prc.telemetry.text.SendingTelemetry"), indicator -> {
                try {
                    int processed = 0;
                    while (isCollectionEnabled() && processed < MAX_BATCHES_PER_SEND) {
                        telemetryCache.preparePendingReports();
                        TelemetryReport report = telemetryCache.nextPendingReport();
                        if (report == null) break;
                        if (processed > 0) {
                            long delay = randomLong(MIN_BATCH_SEND_INTERVAL_MILLIS, MAX_BATCH_SEND_INTERVAL_MILLIS + 1);
                            if (!Threads.sleep(delay)) break;

                            if (!isCollectionEnabled()) break;
                        }
                        try {
                            telemetrySender.submitReport(report);
                            telemetryCache.acknowledge(report.batchId());
                            retryPolicy.reset();
                        } catch (RejectedReportException e) {
                            conditionallyLog(e);
                            telemetryCache.acknowledge(report.batchId());
                        }
                        processed++;
                    }
                } catch (Throwable e) {
                    retryPolicy.recordFailure(e);
                    conditionallyLog(e);
                } finally {
                    sending.set(false);
                }
            }, () -> sending.set(false));
        } catch (Throwable e) {
            if (acquired) {
                retryPolicy.recordFailure(e);
                sending.set(false);
            }
            conditionallyLog(e);
        }
    }

    @Override
    public void readState(Element element) {
        super.readState(element);
        synchronized (telemetryConsent) {
            telemetryConsent.readState(element);
            telemetryCache.clear();
            retryPolicy.reset();
            if (!isCollectionEnabled()) return;

            try {
                telemetryCache.readState(element);
                retryPolicy.readState(element);
            } catch (RuntimeException exception) {
                conditionallyLog(exception);
            }
        }
    }


    @Override
    public void writeState(Element element) {
        super.writeState(element);
        while (true) {
            TelemetryBatchStateSnapshot snapshot;
            synchronized (telemetryConsent) {
                if (!isCollectionEnabled()) {
                    telemetryConsent.writeState(element);
                    return;
                }
                snapshot = telemetryCache.stateSnapshot();
            }

            Element cacheState = new Element("telemetry-cache");
            snapshot.writeState(cacheState);

            synchronized (telemetryConsent) {
                if (!isCollectionEnabled() || !telemetryCache.isCurrent(snapshot)) continue;
                telemetryConsent.writeState(element);
                element.addContent(cacheState.removeContent());
                retryPolicy.writeState(element);
                return;
            }
        }
    }

}
