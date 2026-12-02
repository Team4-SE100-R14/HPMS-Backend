package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * What the screens are told when a doctor calls a patient in: which queue number to call, in which department, and
 * by whom. It carries no name of the patient, since a screen in the waiting hall shows only the number.
 */
public record EncounterCalledEvent(
        String encounterId,
        String departmentCode,
        Integer queueNumber,
        String doctorName,
        Instant calledAt
) {
}
