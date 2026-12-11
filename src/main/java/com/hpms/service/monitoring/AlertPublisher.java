package com.hpms.service.monitoring;

/**
 * Where the rule engine and the alert desk hand what happened to the live dashboard (UC-REC-05.3.a). They only know
 * this interface; the SSE broadcast implements it. Nothing is published before its transaction has committed, and a
 * failure to publish never undoes what is stored: staff still find the alert among the unacknowledged ones.
 */
public interface AlertPublisher {

    /** A stored alert, to be broadcast to its ward and kept for replay. */
    void publish(AlertNotification alert);

    /** The latest values of a patient, broadcast silently and not kept for replay. */
    void publishTelemetry(VitalsTelemetry telemetry);

    /** An alert that was taken over, broadcast so the other screens close its banner. */
    void publishAcknowledged(AlertAcknowledgement acknowledgement);

    /** A voided sheet, broadcast so the bed card falls back to the newest valid sheet and its alerts are marked. */
    void publishVoided(SheetVoidedNotification voided);

    /** A bed that was given, released or put out of use, broadcast silently so the bed card changes on every board. */
    void publishBedUpdated(BedUpdatedNotification bed);
}
