package com.hpms.constant;

import java.time.Duration;
import java.time.LocalDate;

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

    /** Name of the event that tells a screen a Code Red patient was put at the head of its queue. */
    public static final String CODE_RED_STREAM_EVENT_NAME = "CODE_RED";

    /** Name of the event that reminds the front desk that the identity of a Code Red patient is about to be due. */
    public static final String IDENTITY_DUE_STREAM_EVENT_NAME = "CODE_RED_IDENTITY_DUE";

    /** One user may start this many Code Red visits within the window; a button pressed by mistake or in a loop stops here. */
    public static final int CODE_RED_MAX_PER_WINDOW = 5;
    public static final Duration CODE_RED_WINDOW = Duration.ofMinutes(10);

    /** A Code Red patient is called {@code CODE RED - 26-0450}: the year and the number of the patient code. */
    public static final String CODE_RED_NAME_PREFIX = "CODE RED - ";

    /** What a temporary patient carries in the columns that cannot be empty, until the identity is entered. */
    public static final LocalDate TEMPORARY_PATIENT_BIRTH_DATE = LocalDate.of(1900, 1, 1);
    public static final String TEMPORARY_PATIENT_GENDER = "OTHER";
    public static final String TEMPORARY_PATIENT_PHONE = "0000000000";
    public static final String TEMPORARY_PATIENT_CONTACT_NAME = "Chưa xác định";

    /** Roles that may start a Code Red visit; a nurse only from the emergency department. */
    public static final String CODE_RED_STARTERS = "hasAnyRole('RECEPTIONIST', 'NURSE')";

    /** Roles that may read a queue; a nurse or a doctor only sees the queues of their own departments. */
    public static final String QUEUE_VIEWERS = "hasAnyRole('RECEPTIONIST', 'NURSE', 'DOCTOR')";
}
