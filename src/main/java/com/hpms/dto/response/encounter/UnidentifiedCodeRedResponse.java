package com.hpms.dto.response.encounter;

import com.hpms.repository.consultation.UnidentifiedCodeRedRow;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A Code Red visit still waiting for the real identity of its patient. The oldest come first, so the list works as a
 * to-do list; a case leaves it as soon as the identity is entered. It holds no personal data of the patient.
 */
public record UnidentifiedCodeRedResponse(
        String encounterId,
        String patientId,
        String temporaryName,
        Integer queueNumber,
        LocalDate queueDate,
        String status,
        String patientCondition,
        Instant createdAt,
        long waitingHours
) {

    public static UnidentifiedCodeRedResponse from(UnidentifiedCodeRedRow row, Instant now) {
        return new UnidentifiedCodeRedResponse(row.encounterId(), row.patientId(), row.temporaryName(),
                row.queueNumber(), row.queueDate(), row.status(), row.patientCondition(), row.createdAt(),
                Duration.between(row.createdAt(), now).toHours());
    }
}
