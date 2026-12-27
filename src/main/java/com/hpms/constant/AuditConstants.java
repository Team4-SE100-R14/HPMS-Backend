package com.hpms.constant;

/**
 * Fixed values written to {@code system_audit_log}. The database restricts {@code action_type} and
 * {@code outcome} with CHECK constraints, so a new action needs a migration as well as a constant here.
 */
public final class AuditConstants {

    private AuditConstants() {
    }

    // action_type
    public static final String ACTION_ADD = "ADD";
    public static final String ACTION_UPDATE = "UPDATE";
    public static final String ACTION_DELETE = "DELETE";
    public static final String ACTION_LOCK = "LOCK";
    public static final String ACTION_RESET_MFA = "RESET_MFA";
    public static final String ACTION_LOGIN = "LOGIN";
    public static final String ACTION_AUTO_LOCK = "AUTO_LOCK";
    public static final String ACTION_LOGOUT = "LOGOUT";
    public static final String ACTION_UNMASK = "UNMASK";
    public static final String ACTION_VIEW = "VIEW";
    public static final String ACTION_CANCEL = "CANCEL";
    public static final String ACTION_SYSTEM_WARNING = "SYSTEM_WARNING";
    public static final String ACTION_EXPORT = "EXPORT";
    public static final String ACTION_TRIGGER_AI_REPORT = "TRIGGER_AI_REPORT";

    /** Who acted when no person did: such an entry has no actor account and names this one in its detail. */
    public static final String SYSTEM_ACTOR = "SYSTEM_DAEMON";

    // outcome
    public static final String OUTCOME_SUCCESS = "SUCCESS";
    public static final String OUTCOME_FAILURE = "FAILURE";

    // data_entity: account management & hospital catalogs
    public static final String ENTITY_DEPARTMENT = "department";
    public static final String ENTITY_STAFF_ACCOUNT = "staff_account";
    public static final String ENTITY_PATIENT_ACCOUNT = "patient_account";
    public static final String ENTITY_PATIENT = "patient";
    public static final String ENTITY_PATIENT_SEARCH = "patient.search";
    /** What a patient reads of their own record through the portal. */
    public static final String ENTITY_PATIENT_PORTAL = "patient.portal";

    /** The lifetime health record of a patient, read by the doctor who is examining the patient. */
    public static final String ENTITY_HEALTH_RECORD = "health_record";

    /** The entries a doctor adds to a patient's record. */
    public static final String ENTITY_DRUG_ALLERGY = "drug_allergy_history";
    public static final String ENTITY_MEDICAL_HISTORY = "medical_history";

    // data_entity: clinical encounter
    public static final String ENTITY_ENCOUNTER = "clinical_encounter";
    public static final String ENTITY_ENCOUNTER_QUEUE = "clinical_encounter.queue";
    /** The visits a doctor has open (in progress or awaiting results), read by that doctor. */
    public static final String ENTITY_MY_ENCOUNTERS = "clinical_encounter.mine";
    public static final String ENTITY_ADDENDUM = "clinical_addendum";

    // data_entity: inpatient admissions
    public static final String ENTITY_INPATIENT = "inpatient_record";
    public static final String ENTITY_INPATIENT_QUEUE = "inpatient_record.queue";
    public static final String ENTITY_INPATIENT_NOTE = "inpatient_progress_note";
    public static final String ENTITY_BED_BOARD = "bed";
    public static final String ENTITY_BED_ALLOCATION = "bed_usage_history";

    // data_entity: transfers to another hospital
    public static final String ENTITY_HOSPITAL_TRANSFER = "hospital_transfer";

    // data_entity: electronic prescriptions
    public static final String ENTITY_PRESCRIPTION = "prescription";
    public static final String ENTITY_SAFETY_CHECK = "medication_safety_check";

    // data_entity: vital signs
    public static final String ENTITY_VITAL_SIGNS = "vital_signs_record";
    public static final String ENTITY_VITAL_EVALUATION = "vital_signs_evaluation";
    public static final String ENTITY_MEDICAL_ALERT = "medical_alert";
    public static final String ENTITY_MONITORING_CONFIG = "monitoring_config";

    // data_entity: paraclinical orders and results
    public static final String ENTITY_PARACLINICAL_SERVICE = "paraclinical_service";
    public static final String ENTITY_PARACLINICAL_ORDER = "paraclinical_order";
    public static final String ENTITY_PARACLINICAL_DETAIL = "paraclinical_order_detail";
    public static final String ENTITY_MEDIA_ATTACHMENT = "media_attachment";

    // data_entity: reports
    public static final String ENTITY_REPORT_EXPORT = "report.export";
    public static final String ENTITY_AI_REPORT = "report.ai";

    // data_entity: authentication
    public static final String ENTITY_PASSWORD = "auth.password";
    public static final String ENTITY_PASSWORD_CHANGE = "auth.password.change";
    public static final String ENTITY_MFA_ENROLLMENT = "auth.mfa.enrollment";
    public static final String ENTITY_MFA_TOTP = "auth.mfa.totp";
    public static final String ENTITY_MFA_RECOVERY = "auth.mfa.recovery";
    public static final String ENTITY_RECOVERY_CODES = "auth.mfa.recovery-codes";
    public static final String ENTITY_REFRESH_REUSE = "auth.refresh.reuse";
    public static final String ENTITY_LOGOUT = "auth.logout";
    public static final String ENTITY_LOGOUT_ALL = "auth.logout.all";
    public static final String ENTITY_WORKSTATION_LOCK = "auth.workstation.lock";
    public static final String ENTITY_WORKSTATION_UNLOCK = "auth.workstation.unlock";
}
