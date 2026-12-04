package com.hpms.service.monitoring;

import com.hpms.enums.VitalParameter;
import com.hpms.service.monitoring.rule.ThresholdBand;

import java.time.Duration;

/**
 * The thresholds and the alerting policy, kept in the database so they can change without a release. Reads are served
 * from memory and refreshed every minute, so a change reaches every node within that time.
 */
public interface MonitoringConfigProvider {

    ThresholdBand band(VitalParameter parameter);

    /** Yellow parameters needed for a Yellow alert. */
    int yellowParameterCount();

    /** How long an alert of the same parameter and level is not repeated. */
    Duration suppressionWindow();

    /** Reads everything again at once. */
    void refresh();
}
