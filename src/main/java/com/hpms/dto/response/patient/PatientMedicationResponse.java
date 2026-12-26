package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * One medicine the patient is taking now: what it is, how to take it, the days it is prescribed for and where it
 * comes from. {@code endDate} is the last day of the course (the prescription's day plus its duration), and
 * {@code daysLeft} is 0 on that last day. A value that was never recorded is {@code null}.
 */
public record PatientMedicationResponse(
        String medicationName,
        String activeIngredient,
        String strength,
        String usageFrequency,
        String dosageInstructions,
        String doctorInstructions,
        String administrationRoute,
        Integer quantity,
        String unit,
        Integer durationDays,
        LocalDate startDate,
        LocalDate endDate,
        long daysLeft,
        String status,
        String prescriptionCode,
        String encounterId,
        String doctorName
) {
    public PatientMedicationResponse(
            String medicationName,
            String activeIngredient,
            String strength,
            String usageFrequency,
            String dosageInstructions,
            String administrationRoute,
            Integer quantity,
            String unit,
            Integer durationDays,
            LocalDate startDate,
            LocalDate endDate,
            long daysLeft,
            String status,
            String prescriptionCode,
            String encounterId,
            String doctorName) {
        this(medicationName, activeIngredient, strength, usageFrequency, dosageInstructions, null,
                administrationRoute, quantity, unit, durationDays, startDate, endDate, daysLeft, status,
                prescriptionCode, encounterId, doctorName);
    }
}
