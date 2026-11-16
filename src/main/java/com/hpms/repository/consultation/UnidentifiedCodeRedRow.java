package com.hpms.repository.consultation;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A Code Red visit whose patient has not been identified yet, as the list of cases waiting for an identity shows it.
 * Like a queue line it holds no citizen ID, phone number or address.
 */
public record UnidentifiedCodeRedRow(
        String encounterId,
        String patientId,
        String temporaryName,
        Integer queueNumber,
        LocalDate queueDate,
        String status,
        String patientCondition,
        Instant createdAt
) {
}
