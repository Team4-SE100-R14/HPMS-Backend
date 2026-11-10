package com.hpms.constant;

/**
 * Policy values for protected personal data (REQ-ADM-06).
 */
public final class PiiConstants {

    private PiiConstants() {
    }

    /** Plaintext must not stay on screen longer than this. */
    public static final int UNMASK_DISPLAY_SECONDS = 30;

    /** Admission status in which the attending doctor may see the patient's identity data (DangDieuTri). */
    public static final String INPATIENT_UNDER_TREATMENT = "UNDER_TREATMENT";

    /** {@code target_id} of the audit log is limited to this many characters. */
    public static final int MAX_AUDIT_TARGET_ID_LENGTH = 50;
}
