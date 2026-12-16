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
    public static final int PRIORITY_NON_EMERGENCY = 2;

    /** The two queues of the reception. */
    public static final String DEPARTMENT_EMERGENCY = "DEP_EMERGENCY";
    public static final String DEPARTMENT_OUTPATIENT = "DEP_OUTPATIENT";

    /** A queue number is taken again when the database is too busy, up to this many attempts. */
    public static final int MAX_RECEPTION_ATTEMPTS = 3;

    /** Connections a reception holds at its peak: its transaction's own and the one the code generator opens. */
    public static final int CONNECTIONS_PER_RECEPTION = 2;

    /** The pool size assumed when the data source is not a Hikari pool (Hikari's own default). */
    public static final int DEFAULT_POOL_SIZE = 10;

    /** How long a reception waits for its turn before the receptionist is told the system is busy. */
    public static final Duration RECEPTION_MAX_WAIT = Duration.ofSeconds(10);

    /** Page sizes of a queue listing. */
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    /** Name of the event that tells a screen a patient joined its queue. */
    public static final String QUEUED_EVENT_NAME = "ENCOUNTER_QUEUED";

    /** Name of the event that tells a screen a doctor called a patient in. */
    public static final String CALLED_EVENT_NAME = "ENCOUNTER_CALL";

    /** Name of the event that tells a screen the system locked a visit left open for 24 hours. */
    public static final String AUTO_LOCKED_EVENT_NAME = "ENCOUNTER_AUTO_LOCKED";

    /**
     * A screen that reconnects with {@code Last-Event-ID} is sent what it missed, from the last events of each
     * department: at most this many, and none older than the window. What the buffer no longer holds is read again
     * from the queue in the database.
     */
    public static final int REPLAY_BUFFER_EVENTS_PER_DEPARTMENT = 500;
    public static final Duration REPLAY_WINDOW = Duration.ofMinutes(5);

    /** A comment sent now and then keeps proxies from closing a stream that has nothing to say. */
    public static final Duration HEARTBEAT_INTERVAL = Duration.ofSeconds(15);

    /** Roles that may read a queue; a nurse or a doctor only sees the queues of their own departments. */
    public static final String CAN_READ_QUEUE_EXPRESSION = "hasAnyRole('RECEPTIONIST', 'NURSE', 'DOCTOR')";
}
