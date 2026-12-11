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

    /** Prefix of a generated progress note code, {@code PN-YY-xxxx}. */
    public static final String NOTE_CODE_PREFIX = "PN";

    /** Length of the narrative of a progress note once its edges are trimmed, and of each text of a note. */
    public static final int NOTE_NARRATIVE_MIN_LENGTH = 10;
    public static final int NOTE_TEXT_MAX_LENGTH = 2000;

    /** Progress note history paging: the page a client gets when it sends none, and the largest page it may ask for. */
    public static final int NOTE_DEFAULT_PAGE_SIZE = 20;
    public static final int NOTE_MAX_PAGE_SIZE = 100;

    /** Part of the request fingerprint, so a key of a note cannot stand for another operation. */
    public static final String NOTE_FINGERPRINT_OPERATION = "PROGRESS_NOTE";

    /** Roles that may read the progress notes of a record of their department; only doctors in charge write them. */
    public static final String NOTE_READERS = "hasAnyRole('NURSE', 'DOCTOR')";

    /** Roles that may read the bed board; they see the beds of their own departments only. */
    public static final String BED_READERS = "hasAnyRole('NURSE', 'DOCTOR')";

    /** {@code inpatient_record.status} of a patient lying in a bed. */
    public static final String BED_OCCUPANT_STATUS = InpatientStatus.UNDER_TREATMENT.name();

    /** Roles that may give a waiting patient a bed; they do it for the records of their own departments only. */
    public static final String BED_ASSIGNERS = "hasAnyRole('NURSE', 'DOCTOR')";

    /** Reason written in the history of a bed that a patient was given. */
    public static final String BED_ALLOCATION_REASON = "Xếp giường cho bệnh nhân nhập viện";

    /** The unique indexes that allow one open stay per bed and one per patient (migration of the allocation). */
    public static final String UNIQUE_OPEN_USAGE_PER_BED = "uq_bed_usage_one_open_per_bed";
    public static final String UNIQUE_OPEN_USAGE_PER_INPATIENT = "uq_bed_usage_one_open_per_inpatient";

    /** Roles that may move a patient to another bed, and confirm that a bed is clean and ready again. */
    public static final String BED_TRANSFERRERS = "hasAnyRole('NURSE', 'DOCTOR')";

    /** Length of the reason a patient is moved to another bed, once its edges are trimmed. */
    public static final int TRANSFER_REASON_MIN_LENGTH = 5;
    public static final int TRANSFER_REASON_MAX_LENGTH = 255;

    /** Reasons written in the history of a bed: the one a patient left, and the one that is ready again. */
    public static final String BED_RELEASED_REASON = "Bệnh nhân chuyển sang giường khác, chờ vệ sinh hoặc bảo trì";
    /** The release reason a stay gets when the patient is moved to another bed. */
    public static final String BED_TRANSFER_RELEASE_REASON = "BED_TRANSFER";
    public static final String BED_READY_REASON = "Đã vệ sinh hoặc bảo trì xong, sẵn sàng sử dụng";

    /** Length of each text a doctor writes when the patient leaves: the conclusion, the condition and the advice. */
    public static final int DISCHARGE_TEXT_MIN_LENGTH = 10;
    public static final int DISCHARGE_TEXT_MAX_LENGTH = 2000;

    /** The release reason of the stay that ends with the discharge, and the reason written in the bed history. */
    public static final String DISCHARGE_RELEASE_REASON = "DISCHARGE";
    public static final String BED_DISCHARGE_REASON = "Bệnh nhân xuất viện, chờ vệ sinh hoặc bảo trì";

    /** Prefix of a generated bed usage history id. */
    public static final String BED_USAGE_ID_PREFIX = "bu_";

    /** Prefix of a generated bed status history id. */
    public static final String BED_STATUS_HISTORY_ID_PREFIX = "bsh_";

    /** Roles that may read the inpatient departments and their doctors, to fill the admission form. */
    public static final String DEPARTMENT_READERS = "hasAnyRole('NURSE', 'DOCTOR')";
}
