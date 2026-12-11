package com.hpms.repository.inpatient;

import java.math.BigDecimal;
import java.time.Instant;

/** One parameter of the newest valid vital sign sheet of an inpatient, with the level it was classified at. */
public record BedReadingRow(
        String inpatientId,
        Instant measuredAt,
        String parameterName,
        BigDecimal measuredValue,
        String thresholdLevel) {
}
