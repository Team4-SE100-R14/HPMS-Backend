package com.hpms.dto.response.paraclinical;

/**
 * A service line after a technician acted on it, with the status its order has now, so the screen can show both
 * without a second request.
 */
public record ParaclinicalDetailUpdateResponse(
        String orderId,
        String orderStatus,
        ParaclinicalDetailResponse detail) {
}
