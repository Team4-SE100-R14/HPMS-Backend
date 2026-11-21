package com.hpms.service.paraclinical;

import com.hpms.dto.request.paraclinical.CreateParaclinicalOrderRequest;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalServiceResponse;

import java.util.List;

/**
 * UC-CLS-01: a doctor orders paraclinical services for the encounter in progress, and reads the order and its
 * results back.
 */
public interface ParaclinicalOrderService {

    /** The services a doctor may order. */
    List<ParaclinicalServiceResponse> listServices();

    /**
     * Creates the one order of the encounter with a service line per chosen service, and puts the encounter in
     * "awaiting results". Only the examining doctor may, and only while the encounter is in progress.
     *
     * <p><b>Safe to retry.</b> An encounter has at most one order, so the encounter is the natural idempotency key: the
     * same request again (same diagnosis, same set of services) answers with the order that exists, marked as a
     * replay, whatever state it has reached since. A different request for an encounter that has an order is still
     * refused with 409.
     */
    Idempotent<ParaclinicalOrderResponse> create(String encounterId, CreateParaclinicalOrderRequest request, String actorUserId);

    /** The encounter's order with every line, result and file; only for the examining doctor. */
    ParaclinicalOrderResponse get(String encounterId, String actorUserId);
}
