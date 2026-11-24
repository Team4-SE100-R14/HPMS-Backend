package com.hpms.dto.response.paraclinical;

import java.time.Instant;

/**
 * The data of the {@code paraclinical-order-completed} server-sent event. It names the order only; the doctor reads
 * the results themselves through the normal endpoint, so no clinical data travels in the event.
 */
public record OrderCompletedNotification(String orderId, String encounterId, Instant completedAt) {

    public static final String EVENT_NAME = "paraclinical-order-completed";
}
