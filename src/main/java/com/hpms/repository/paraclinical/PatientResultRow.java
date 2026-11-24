package com.hpms.repository.paraclinical;

import java.time.Instant;

/**
 * One line of the patient's list of paraclinical results: the service line and the order it belongs to, what it is,
 * when it was completed, the visit it belongs to and how many files are attached to it.
 */
public record PatientResultRow(String detailId, String orderId, String serviceName, String serviceType,
                               Instant completedTime, String encounterId, long attachmentCount) {
}
