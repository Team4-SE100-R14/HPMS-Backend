package com.hpms.dto.response.account;


/**
 * The account a patient has just opened: they sign in with {@code username}, which is their patient code.
 */
public record PatientAccountResponse(String patientCode, String username) {
}
