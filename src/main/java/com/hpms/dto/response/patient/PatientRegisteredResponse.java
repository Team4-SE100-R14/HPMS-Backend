package com.hpms.dto.response.patient;

/**
 * Result of registering a patient: the new patient and their lifetime health record, plus a hint when another
 * patient already uses the same phone number (allowed, but the receptionist should check it is not a duplicate).
 */
public record PatientRegisteredResponse(
        PatientSummaryResponse patient,
        boolean phoneSharedWithOtherPatient
) {
}
