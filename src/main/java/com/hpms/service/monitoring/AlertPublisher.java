package com.hpms.service.monitoring;

/**
 * Where the rule engine hands what it decided to the live dashboard (UC-REC-05.3.a). The engine only knows this
 * interface; the SSE broadcast implements it.
 */
public interface AlertPublisher {

    /** A stored alert, to be broadcast to the ward. */
    void publish(AlertNotification alert);

    /** Silent telemetry of the parameters that the cooldown held back. */
    void publishSuppressed(SuppressedTelemetry telemetry);
}
