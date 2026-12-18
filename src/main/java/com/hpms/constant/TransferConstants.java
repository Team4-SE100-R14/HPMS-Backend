package com.hpms.constant;

/** Transfer of a patient to another hospital: code prefix, field limits and the texts the system writes. */
public final class TransferConstants {

    private TransferConstants() {
    }

    /** Prefix of a generated transfer form code, {@code CV-YY-xxxx}. */
    public static final String TRANSFER_CODE_PREFIX = "CV";

    /** Length of each clinical text of the form once its edges are trimmed. */
    public static final int TEXT_MIN_LENGTH = 10;
    public static final int TEXT_MAX_LENGTH = 2000;

    /** Longest name of a person, of a place, longest qualification and longest address. */
    public static final int PERSON_NAME_MAX_LENGTH = 100;
    public static final int DESTINATION_NAME_MAX_LENGTH = 255;
    public static final int QUALIFICATION_MAX_LENGTH = 255;
    public static final int ADDRESS_MAX_LENGTH = 500;

    /** Shape of the phone number of the contact at the other hospital. */
    public static final String PHONE_PATTERN = "\\+?[0-9][0-9 .()-]{6,18}";

    /** Length of the reason a form is cancelled. */
    public static final int CANCEL_REASON_MIN_LENGTH = 5;
    public static final int CANCEL_REASON_MAX_LENGTH = 255;

    /** Cancel reason of a form whose visit the 24-hour job locked. */
    public static final String AUTO_LOCK_CANCEL_REASON = "Phiếu khám tự khóa sau 24 giờ";

    /** Why the draft prescription of a visit was cancelled when the patient left, as the audit trail tells it. */
    public static final String DRAFT_CANCEL_REASON = "TRANSFER_OUT";
}
