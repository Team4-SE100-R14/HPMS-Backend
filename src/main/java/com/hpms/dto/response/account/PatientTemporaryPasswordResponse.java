package com.hpms.dto.response.account;


/**
 * A new temporary password for a patient, shown once so the administrator can hand it over in person. The
 * patient must replace it at the next sign-in.
 */
public record PatientTemporaryPasswordResponse(String patientCode, String temporaryPassword) {

    /** Keeps the password out of accidental logging. */
    @Override
    public String toString() {
        return "PatientTemporaryPasswordResponse[patientCode=" + patientCode + "]";
    }
}
