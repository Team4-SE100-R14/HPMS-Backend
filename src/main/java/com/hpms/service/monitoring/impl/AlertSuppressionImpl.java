package com.hpms.service.monitoring.impl;

import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.VitalParameterResultRepository;
import com.hpms.service.monitoring.AlertCooldownStore;
import com.hpms.service.monitoring.AlertSuppression;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The cooldown lives in Redis. While Redis cannot be reached the decision is taken from the alerts and parameter
 * results in the database instead: slower and not atomic, but an outage then costs at most an alert too many, never
 * a missed one.
 */
@Service
public class AlertSuppressionImpl implements AlertSuppression {

    private static final Logger log = LoggerFactory.getLogger(AlertSuppressionImpl.class);

    private final AlertCooldownStore store;
    private final MonitoringConfigProvider config;
    private final MedicalAlertParameterRepository alertParameters;
    private final VitalParameterResultRepository results;
    private final Clock clock;

    public AlertSuppressionImpl(AlertCooldownStore store, MonitoringConfigProvider config,
                                MedicalAlertParameterRepository alertParameters,
                                VitalParameterResultRepository results, Clock clock) {
        this.store = store;
        this.config = config;
        this.alertParameters = alertParameters;
        this.results = results;
        this.clock = clock;
    }

    @Override
    public boolean admit(String inpatientId, VitalParameter parameter, VitalLevel level) {
        Duration window = config.suppressionWindow();
        try {
            if (level == VitalLevel.YELLOW && store.isActive(inpatientId, parameter, VitalLevel.RED)) {
                return false;
            }
            return store.acquire(inpatientId, parameter, level, window);
        } catch (RuntimeException e) {
            log.warn("Cooldown store unavailable, deciding from the database: {}", e.toString());
            return !alertedWithinWindow(inpatientId, parameter, level, window);
        }
    }

    @Override
    public void release(String inpatientId, VitalParameter parameter, VitalLevel level) {
        try {
            store.release(inpatientId, parameter, level);
        } catch (RuntimeException e) {
            log.warn("Could not release the cooldown of {} {}: {}", parameter, level, e.toString());
        }
    }

    @Override
    public void reset(String inpatientId, VitalParameter parameter) {
        try {
            store.clear(inpatientId, parameter);
        } catch (RuntimeException e) {
            // the sheet's own Normal result is stored, and the database fallback reads it
            log.warn("Could not clear the cooldown of {}: {}", parameter, e.toString());
        }
    }

    /** A Yellow also counts the Reds of the window; a return to normal after the last alert lifts the cooldown. */
    private boolean alertedWithinWindow(String inpatientId, VitalParameter parameter, VitalLevel level,
                                        Duration window) {
        List<String> levels = level == VitalLevel.YELLOW
                ? List.of(VitalLevel.YELLOW.name(), VitalLevel.RED.name())
                : List.of(VitalLevel.RED.name());
        Instant lastAlert = alertParameters.lastAlertedSince(inpatientId, parameter.name(), levels,
                clock.instant().minus(window));
        return lastAlert != null && !results.existsByInpatientIdAndParameterNameAndThresholdLevelAndEvaluatedAtAfter(
                inpatientId, parameter.name(), VitalLevel.NORMAL.name(), lastAlert);
    }
}
