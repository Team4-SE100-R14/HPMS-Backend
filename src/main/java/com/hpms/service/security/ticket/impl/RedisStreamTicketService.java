package com.hpms.service.security.ticket.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.RedisKeys;
import com.hpms.dto.response.auth.StreamTicketResponse;
import com.hpms.enums.StreamType;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.security.ticket.StreamTicketService;
import com.hpms.service.security.token.TokenRevocationStore;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Keeps tickets in Redis under the SHA-256 of the ticket, so a dump of Redis holds nothing that can be used. A ticket
 * is read with GETDEL, which makes it single-use even when two requests race for it.
 */
@Service
public class RedisStreamTicketService implements StreamTicketService {

    private static final SecureRandom RANDOM = new SecureRandom();

    /** What a ticket stands for: just enough to rebuild the claims the stream controllers read. */
    record Grant(StreamType stream, String subject, String sessionId, String role, List<String> departments,
                 long tokenExpiresAtEpochSecond) {
    }

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final TokenRevocationStore revocationStore;
    private final Clock clock;

    public RedisStreamTicketService(StringRedisTemplate redis, ObjectMapper objectMapper,
                                    TokenRevocationStore revocationStore, Clock clock) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.revocationStore = revocationStore;
        this.clock = clock;
    }

    @Override
    public StreamTicketResponse issue(Jwt accessToken, StreamType stream) {
        String role = accessToken.getClaimAsString(AuthConstants.CLAIM_ROLE);
        List<String> departments = accessToken.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS);
        departments = departments == null ? List.of() : departments;
        // 1. Same rules as opening the stream itself: a ticket is never a way around them.
        if (!stream.allows(role) || (stream == StreamType.ALERTS && departments.isEmpty())) {
            throw new AppException(SystemErrorCode.FORBIDDEN);
        }
        // 2. The ticket carries the expiry of the access token, so exchanging it does not extend the session.
        Grant grant = new Grant(stream, accessToken.getSubject(),
                accessToken.getClaimAsString(AuthConstants.CLAIM_SESSION_ID), role, departments,
                accessToken.getExpiresAt().getEpochSecond());
        String ticket = newTicket();
        redis.opsForValue().set(RedisKeys.STREAM_TICKET + sha256(ticket), objectMapper.writeValueAsString(grant),
                AuthConstants.STREAM_TICKET_TTL);
        return new StreamTicketResponse(ticket, AuthConstants.STREAM_TICKET_TTL.toSeconds());
    }

    @Override
    public Optional<Jwt> redeem(String ticket, StreamType stream) {
        String stored = redis.opsForValue().getAndDelete(RedisKeys.STREAM_TICKET + sha256(ticket));
        if (stored == null) {
            return Optional.empty();
        }
        Grant grant = objectMapper.readValue(stored, Grant.class);
        Instant now = clock.instant();
        Instant tokenExpiresAt = Instant.ofEpochSecond(grant.tokenExpiresAtEpochSecond());
        boolean usable = grant.stream() == stream
                && tokenExpiresAt.isAfter(now)
                && (grant.sessionId() == null || !revocationStore.isSessionRevoked(grant.sessionId()));
        return usable ? Optional.of(jwtOf(grant, now, tokenExpiresAt)) : Optional.empty();
    }

    /** The token the controllers expect: same subject, session, role, departments and expiry as the original. */
    private static Jwt jwtOf(Grant grant, Instant issuedAt, Instant expiresAt) {
        Jwt.Builder builder = Jwt.withTokenValue("stream-ticket")
                .header("alg", "none")
                .issuer(AuthConstants.JWT_ISSUER)
                .subject(grant.subject())
                .claim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_ACCESS)
                .claim(AuthConstants.CLAIM_ROLE, grant.role())
                .claim(AuthConstants.CLAIM_DEPARTMENT_IDS, grant.departments())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt);
        if (grant.sessionId() != null) {
            builder.claim(AuthConstants.CLAIM_SESSION_ID, grant.sessionId());
        }
        return builder.build();
    }

    private static String newTicket() {
        byte[] bytes = new byte[AuthConstants.STREAM_TICKET_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }
}
