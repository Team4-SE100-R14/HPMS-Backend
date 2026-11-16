package com.hpms.constant;

import java.time.Duration;

/**
 * Policy values for the reception of a visit (UC-ADM-03): classification, queue and numbering.
 */
public final class EncounterConstants {

    private EncounterConstants() {
    }

    /** Prefix of a generated visit code, {@code PK-YY-xxxx}. */
    public static final String ENCOUNTER_CODE_PREFIX = "PK";

    /** Length of the reason for the visit (US-01.3). */
    public static final int CHIEF_COMPLAINT_MIN = 3;
    public static final int CHIEF_COMPLAINT_MAX = 255;

    /** Priority of an emergency visit; the lowest number is called first. */
    public static final int PRIORITY_EMERGENCY = 1;
    /** Priority of every other visit, called in order of arrival. */
    public static final int PRIORITY_STANDARD = 2;

    /** The two queues of the reception. */
    public static final String DEPARTMENT_EMERGENCY = "DEP_EMERGENCY";
    public static final String DEPARTMENT_OUTPATIENT = "DEP_OUTPATIENT";

    /** A queue number is taken again when the database is too busy, up to this many attempts. */
    public static final int MAX_QUEUE_ATTEMPTS = 3;

    /** Page sizes of a queue listing. */
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    /** Name of the event that tells a screen a patient joined its queue. */
    public static final String STREAM_EVENT_NAME = "ENCOUNTER_QUEUED";

    /**
     * A screen that reconnects with {@code Last-Event-ID} is sent what it missed, from the last events of each
     * department: at most this many, and none older than the window. What the buffer no longer holds is read again
     * from the queue in the database.
     */
    public static final int REPLAY_BUFFER_SIZE = 500;
    public static final Duration REPLAY_WINDOW = Duration.ofMinutes(5);

    /** A comment sent now and then keeps proxies from closing a stream that has nothing to say. */
    public static final Duration HEARTBEAT_INTERVAL = Duration.ofSeconds(15);

    /**
     * A visit that is not signed within this time of its reception is locked by the system (US-02.5): it becomes
     * completed with this note, and the prescription drafts it still has are cancelled.
     */
    public static final Duration AUTO_LOCK_AFTER = Duration.ofHours(24);
    public static final String AUTO_LOCK_NOTE = "AUTO_LOCKED_24H_INACTIVITY";
    /** The job locks this many visits per transaction, and at most this many transactions per run. */
    public static final int AUTO_LOCK_BATCH_SIZE = 100;
    public static final int AUTO_LOCK_MAX_BATCHES = 50;

    /** {@code prescription.status} values the automatic lock deals with. */
    public static final String PRESCRIPTION_DRAFT = "DRAFT";
    public static final String PRESCRIPTION_CANCELLED = "CANCELLED";

    /** Roles that may read a queue; a nurse or a doctor only sees the queues of their own departments. */
    public static final String QUEUE_VIEWERS = "hasAnyRole('RECEPTIONIST', 'NURSE', 'DOCTOR')";
}
