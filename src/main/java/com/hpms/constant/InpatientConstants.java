package com.hpms.constant;

import com.hpms.enums.InpatientStatus;

import java.util.List;

/**
 * Inpatient admission: code prefix, field limits, the departments that take inpatients and the audit reasons.
 */
public final class InpatientConstants {

    private InpatientConstants() {
    }

    /** Prefix of a generated inpatient record code, {@code BA-YY-xxxx}. */
    public static final String ADMISSION_CODE_PREFIX = "BA";

    /** Length of the admission diagnosis once its edges are trimmed. */
    public static final int DIAGNOSIS_MIN_LENGTH = 5;
    public static final int DIAGNOSIS_MAX_LENGTH = 500;

    /** Longest identifier a request may carry for a department or a doctor, and the longest ICD-10 code. */
    public static final int CODE_MAX_LENGTH = 50;
    public static final int ICD10_CODE_MAX_LENGTH = 20;

    /** {@code health_record.status} of a record that no longer takes new entries. */
    public static final String LOCKED_HEALTH_RECORD_STATUS = "LOCKED";

    /** The unique index that allows one open inpatient record per health record (migration of the admission). */
    public static final String UNIQUE_OPEN_ADMISSION = "uq_inpatient_one_open_per_record";

    /** Only a department of this type takes inpatients ({@code department.department_type}). */
    public static final String TREATMENT_DEPARTMENT_TYPE = "INPATIENT";

    /** An inpatient record in one of these statuses is still open: a patient has at most one of them. */
    public static final List<String> OPEN_STATUSES = List.of(
            InpatientStatus.INITIALIZED.name(), InpatientStatus.UNDER_TREATMENT.name());

    /** Conclusion written on the visit an admission closes: the record code, then the treatment department. */
    public static final String ADMISSION_CONCLUSION_TEMPLATE = "Chỉ định nhập viện, bệnh án %s, khoa %s";

    /** Part of the request fingerprint, so a key of an admission cannot stand for another operation. */
    public static final String FINGERPRINT_OPERATION = "ADMIT";

    /** Waiting queue paging: the page a client gets when it sends none, and the largest page it may ask for. */
    public static final int QUEUE_DEFAULT_PAGE_SIZE = 20;
    public static final int QUEUE_MAX_PAGE_SIZE = 100;

    /** Roles that may read the queue of admissions waiting for a bed; they see their own departments only. */
    public static final String QUEUE_READERS = "hasAnyRole('NURSE', 'DOCTOR')";

    /** Roles that may read the inpatient departments and their doctors, to fill the admission form. */
    public static final String DEPARTMENT_READERS = "hasAnyRole('NURSE', 'DOCTOR')";
}
