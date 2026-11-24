package com.hpms.service.encounter;

import com.hpms.exception.ClinicalErrorCode;

/**
 * Thrown inside a transaction when a request is refused for who asked or the state of the encounter. The service
 * catches it after the transaction has ended, records the refusal in the audit trail (which needs its own
 * transaction, hence its own connection) and answers with the matching {@code AppException}. Recording it from inside
 * would hold two connections for one request.
 */
public final class EncounterRefusal extends RuntimeException {

    private final transient ClinicalErrorCode error;
    private final String reason;

    public EncounterRefusal(ClinicalErrorCode error, String reason) {
        super(reason, null, false, false);
        this.error = error;
        this.reason = reason;
    }

    public ClinicalErrorCode error() {
        return error;
    }

    /** Short fixed code of why, written to the audit trail. */
    public String reason() {
        return reason;
    }
}
