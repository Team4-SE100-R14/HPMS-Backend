package com.hpms.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Status and header of a response to an operation that is safe to retry. The first answer carries the status of the
 * change (201 for a creation, 200 otherwise). A retry of a change that was already made answers 200 with
 * {@code Idempotent-Replayed: true}, so a client can tell it did not create anything again. Never cached.
 */
public final class IdempotentResponses {

    public static final String HEADER_REPLAYED = "Idempotent-Replayed";

    private IdempotentResponses() {
    }

    public static ResponseEntity.BodyBuilder of(boolean replayed, HttpStatus statusOfFirstAnswer) {
        ResponseEntity.BodyBuilder builder =
                NoStoreResponses.of(ResponseEntity.status(replayed ? HttpStatus.OK : statusOfFirstAnswer));
        return replayed ? builder.header(HEADER_REPLAYED, "true") : builder;
    }
}
