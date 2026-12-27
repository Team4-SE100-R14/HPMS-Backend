package com.hpms.dto.response.encounter;

/**
 * Updated ABO blood type and Rh factor stored on a patient's lifetime health record.
 */
public record BloodProfileResponse(
        String healthRecordId,
        String bloodType,
        String rhFactor
) {
}
