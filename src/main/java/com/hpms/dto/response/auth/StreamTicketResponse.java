package com.hpms.dto.response.auth;

/** A one-time ticket for opening a stream with {@code ?ticket=}. */
public record StreamTicketResponse(String ticket, long expiresInSeconds) {

    /** Keeps the ticket out of accidental logging. */
    @Override
    public String toString() {
        return "StreamTicketResponse[expiresInSeconds=" + expiresInSeconds + "]";
    }
}
