package com.hpms.service.monitoring.impl;

import com.hpms.service.monitoring.AlertNotification;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.SuppressedTelemetry;
import org.springframework.stereotype.Component;

/** Placeholder until the SSE broadcast exists: the alert is stored and nothing is pushed. Replaced by that broadcast. */
@Component
public class NoOpAlertPublisher implements AlertPublisher {

    @Override
    public void publish(AlertNotification alert) {
        // nothing is listening yet
    }

    @Override
    public void publishSuppressed(SuppressedTelemetry telemetry) {
        // nothing is listening yet
    }
}
