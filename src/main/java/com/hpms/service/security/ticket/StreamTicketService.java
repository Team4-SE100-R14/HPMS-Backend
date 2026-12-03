package com.hpms.service.security.ticket;

import com.hpms.dto.response.auth.StreamTicketResponse;
import com.hpms.enums.StreamType;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

/**
 * Short-lived, single-use tickets that stand in for the access token on an SSE stream URL, because the browser's
 * {@code EventSource} cannot send the Bearer header. A ticket never outlives the access token it was issued from.
 */
public interface StreamTicketService {

    /**
     * Issues a ticket for {@code stream}.
     *
     * @throws com.hpms.exception.AppException {@code FORBIDDEN} when the role may not open the stream, or when the
     *         token has no ward for the alert stream
     */
    StreamTicketResponse issue(Jwt accessToken, StreamType stream);

    /**
     * Spends a ticket. The ticket is gone after this call, whatever the answer.
     *
     * @return the token the ticket stands for, or empty when it is unknown, used, expired, for another stream, or its
     *         session was revoked; the caller must not tell which
     */
    Optional<Jwt> redeem(String ticket, StreamType stream);
}
