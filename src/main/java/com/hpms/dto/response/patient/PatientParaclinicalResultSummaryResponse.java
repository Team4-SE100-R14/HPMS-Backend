package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * One line of the patient's list of paraclinical results: a service line ({@code detailId}) and the order it was
 * requested in ({@code orderId}). Only results the doctor has confirmed are listed, so {@code status} is always
 * {@code COMPLETED}.
 */
public record PatientParaclinicalResultSummaryResponse(
        String detailId,
        String orderId,
        String serviceName,
        String serviceType,
        LocalDate completedAt,
        String status,
        String encounterId,
        long attachmentCount
) {
}
