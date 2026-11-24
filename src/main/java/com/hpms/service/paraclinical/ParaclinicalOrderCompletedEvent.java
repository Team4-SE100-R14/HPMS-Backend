package com.hpms.service.paraclinical;

import java.time.Instant;

/**
 * Published when the last service line of an order gets its result, so the order is complete. Listeners run only
 * after the transaction that completed the order has committed: nobody is told about a result that was rolled back.
 *
 * @param orderId      the completed order
 * @param encounterId  the encounter it belongs to
 * @param doctorUserId login account of the doctor who ordered it, the one to notify
 * @param completedAt  when the last result was saved
 */
public record ParaclinicalOrderCompletedEvent(String orderId, String encounterId, String doctorUserId,
                                              Instant completedAt) {
}
