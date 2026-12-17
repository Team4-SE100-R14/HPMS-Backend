package com.hpms.dto.response.inpatient;

import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;

import java.time.Instant;
import java.util.List;

/**
 * A bed as a card on the bed board. The patient fields are null for a bed with nobody in it; {@code readings} holds
 * the six vital sign parameters of the newest valid sheet for an occupied bed and is empty otherwise.
 */
public record BedCardResponse(
        String bedId,
        String bedLabel,
        BedStatus bedStatus,
        BedCardStatus cardStatus,
        String inpatientId,
        String patientCode,
        String patientName,
        Instant measuredAt,
        List<VitalReading> readings) {

    /** One parameter of the card; {@code value} is null and {@code level} is MISSING when it was not measured. */
    public record VitalReading(String parameter, String value, String level) {
    }
}
