package com.hpms.service.monitoring.impl;

import com.hpms.constant.MonitoringConstants;
import com.hpms.enums.VitalParameter;
import com.hpms.repository.monitoring.MonitoringSettingRepository;
import com.hpms.repository.monitoring.VitalThresholdConfigRepository;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.monitoring.rule.ThresholdBand;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

/**
 * Holds one immutable snapshot of the configuration and replaces it when it is older than a minute. A missing
 * threshold or setting is an error, never a default: silently not alerting on a parameter would be unsafe.
 */
@Component
public class CachedMonitoringConfigProvider implements MonitoringConfigProvider {

    private record Snapshot(Map<VitalParameter, ThresholdBand> bands, int yellowCount, Duration suppression,
                            Instant loadedAt) {
    }

    private final VitalThresholdConfigRepository thresholds;
    private final MonitoringSettingRepository settings;
    private final Clock clock;
    private volatile Snapshot snapshot;

    public CachedMonitoringConfigProvider(VitalThresholdConfigRepository thresholds,
                                          MonitoringSettingRepository settings, Clock clock) {
        this.thresholds = thresholds;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public ThresholdBand band(VitalParameter parameter) {
        ThresholdBand band = current().bands().get(parameter);
        if (band == null) {
            throw new IllegalStateException("No threshold configured for " + parameter);
        }
        return band;
    }

    @Override
    public int yellowParameterCount() {
        return current().yellowCount();
    }

    @Override
    public Duration suppressionWindow() {
        return current().suppression();
    }

    @Override
    public void refresh() {
        snapshot = load();
    }

    private Snapshot current() {
        Snapshot held = snapshot;
        if (isStale(held)) {
            // Double-checked: when the snapshot expires, one thread reloads it and the others wait for that result
            // instead of all querying the database at the same moment.
            synchronized (this) {
                held = snapshot;
                if (isStale(held)) {
                    held = load();
                    snapshot = held;
                }
            }
        }
        return held;
    }

    private boolean isStale(Snapshot held) {
        return held == null || held.loadedAt().plusSeconds(MonitoringConstants.CONFIG_REFRESH_SECONDS)
                .isBefore(clock.instant());
    }

    private Snapshot load() {
        Map<VitalParameter, ThresholdBand> bands = new EnumMap<>(VitalParameter.class);
        thresholds.findAll().forEach(row -> bands.put(VitalParameter.valueOf(row.getParameterName()),
                new ThresholdBand(row.getRedLowMax(), row.getYellowLowMax(), row.getYellowHighMin(),
                        row.getRedHighMin())));
        int yellowCount = setting(MonitoringConstants.SETTING_YELLOW_PARAMETER_COUNT);
        int suppressionMinutes = setting(MonitoringConstants.SETTING_SUPPRESSION_MINUTES);
        return new Snapshot(bands, yellowCount, Duration.ofMinutes(suppressionMinutes), clock.instant());
    }

    private int setting(String key) {
        return settings.findById(key).orElseThrow(() -> new IllegalStateException("No monitoring setting " + key))
                .getSettingValue();
    }
}
