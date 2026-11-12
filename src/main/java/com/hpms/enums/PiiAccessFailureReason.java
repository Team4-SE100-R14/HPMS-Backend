package com.hpms.enums;

/**
 * Why an attempt to reveal masked PII failed. Fixed values, so the audit trail stays searchable and free of
 * free text.
 */
public enum PiiAccessFailureReason {
    NOT_AUTHORIZED,
    PATIENT_NOT_FOUND,
    VALUE_NOT_SET,
    DECRYPTION_FAILED
}
