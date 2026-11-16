package com.hpms.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/**
 * Marks a response as not cacheable. Responses that carry clinical data must never be kept by a browser or proxy.
 */
public final class NoStoreResponses {

    private NoStoreResponses() {
    }

    public static ResponseEntity.BodyBuilder of(ResponseEntity.BodyBuilder builder) {
        return builder.cacheControl(CacheControl.noStore()).header(HttpHeaders.PRAGMA, "no-cache");
    }
}
