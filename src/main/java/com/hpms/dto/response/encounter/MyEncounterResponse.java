package com.hpms.dto.response.encounter;

import com.hpms.repository.consultation.MyEncounterRow;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;

/**
 * A visit the signed-in doctor has open: in progress ({@code IN_PROGRESS}) or awaiting the results of tests
 * ({@code AWAITING_LAB}). It holds what the doctor needs to recognise the visit and open it again; nothing that
 * reaches the patient (citizen ID, phone numbers, address) is part of it.
 *
 * @param startedAt when the doctor called the patient in; {@code null} for a visit that was already under way before
 *                  the time was recorded
 * @param issuedTransferId the transfer form in effect: the patient waits to leave for another hospital; {@code null}
 *                         when there is none
 */
public record MyEncounterResponse(
        String encounterId,
        String status,
        Patient patient,
        String chiefComplaint,
        Integer queueNumber,
        String departmentCode,
        Instant startedAt,
        String issuedTransferId
) {

    /** The patient of the visit; the age instead of the date of birth. */
    public record Patient(String patientId, String fullName, int age, String gender) {
    }

    /** @param ageDay the hospital's calendar day, the one the age is counted on */
    public static MyEncounterResponse fromRow(MyEncounterRow row, LocalDate ageDay) {
        return new MyEncounterResponse(row.encounterId(), row.status(),
                new Patient(row.patientId(), row.patientName(),
                        Period.between(row.patientDateOfBirth(), ageDay).getYears(), row.patientGender()),
                row.chiefComplaint(), row.queueNumber(), row.departmentCode(), row.startedAt(),
                row.issuedTransferId());
    }
}
