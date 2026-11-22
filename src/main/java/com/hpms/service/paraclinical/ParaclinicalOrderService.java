package com.hpms.service.paraclinical;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.paraclinical.CreateParaclinicalOrderRequest;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalServiceResponse;

import java.util.List;

/**
 * The doctor's side of paraclinical work (UC-CLS-01): ordering services for the encounter in progress, reading the
 * orders and their results, and confirming the results were read.
 *
 * <p>An encounter goes {@code IN_PROGRESS -> AWAITING_LAB} when an order is placed and back to {@code IN_PROGRESS} when
 * the order has all its results <b>and</b> the doctor confirms reading them (diagram 3 of the state machine), and may
 * do so several times if more tests come up. So an encounter can have several orders, strictly one after the other: a
 * new order is accepted only when the previous one has been read.
 */
public interface ParaclinicalOrderService {

    /** The services a doctor may order. */
    List<ParaclinicalServiceResponse> listServices();

    /**
     * Creates an order of the encounter with a service line per chosen service, and puts the encounter in "awaiting
     * results". Only the examining doctor may, and only while the encounter is in progress, that is when the previous
     * order (if any) has been read.
     *
     * <p><b>Safe to retry.</b> A client may send an {@code Idempotency-Key}: the same key with the same request again
     * answers with the order that request created, marked as a replay, whatever state it has reached since; the same
     * key with a different request is refused. Without a key, the same request again while its order is still open
     * (not read yet) is taken for a retry. Anything else for an encounter that has an open order is refused with 409.
     *
     * @param idempotencyKey the client's key, 1 to 64 characters, or null
     */
    Idempotent<ParaclinicalOrderResponse> create(String encounterId, CreateParaclinicalOrderRequest request,
                                                 String idempotencyKey, String actorUserId);

    /** Every order of the encounter, oldest first, with lines, results and files; only for the examining doctor. */
    List<ParaclinicalOrderResponse> list(String encounterId, String actorUserId);

    /** One order of the encounter; only for the examining doctor. */
    ParaclinicalOrderResponse get(String encounterId, String orderId, String actorUserId);

    /**
     * The doctor confirms reading the results of a completed order. This is the second half of the edge
     * "ChoKetQuaCLS -> DangKham" of the diagram: the encounter returns to "in progress", so a further order can be
     * placed and the encounter can be signed off. Refused while the order still lacks results.
     *
     * <p><b>Safe to retry.</b> Confirming an order that was already confirmed answers with it, marked as a replay.
     */
    Idempotent<ParaclinicalOrderResponse> acknowledge(String encounterId, String orderId, String actorUserId);
}
