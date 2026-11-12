package com.hpms.service.security.token.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.service.security.token.RevokedSessionValidator;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryTokenRevocationStoreTest {

    private MutableClock clock;
    private InMemoryTokenRevocationStore store;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        store = new InMemoryTokenRevocationStore(clock);
    }

    @Test
    @DisplayName("Should report a session as revoked only until the covered tokens have expired")
    void revocationLapsesWhenTokensExpire() {
        store.revokeSession("ses_1", clock.instant().plus(AuthConstants.ACCESS_TOKEN_TTL));

        assertThat(store.isSessionRevoked("ses_1")).isTrue();
        assertThat(store.isSessionRevoked("ses_other")).isFalse();

        clock.advance(AuthConstants.ACCESS_TOKEN_TTL.minusSeconds(1));
        assertThat(store.isSessionRevoked("ses_1")).isTrue();

        clock.advance(Duration.ofSeconds(1));
        assertThat(store.isSessionRevoked("ses_1")).isFalse();
    }

    @Test
    @DisplayName("Should never shorten an existing revocation")
    void laterExpiryWins() {
        store.revokeSession("ses_1", clock.instant().plus(Duration.ofMinutes(15)));
        store.revokeSession("ses_1", clock.instant().plus(Duration.ofMinutes(1)));

        clock.advance(Duration.ofMinutes(10));

        assertThat(store.isSessionRevoked("ses_1")).isTrue();
    }

    @Test
    @DisplayName("Validator should reject tokens of revoked sessions and ignore tokens without a sid")
    void validatorRejectsRevokedSessions() {
        store.revokeSession("ses_1", clock.instant().plus(Duration.ofMinutes(15)));
        RevokedSessionValidator validator = new RevokedSessionValidator(store);

        assertThat(validator.validate(tokenWithSid("ses_1")).hasErrors()).isTrue();
        assertThat(validator.validate(tokenWithSid("ses_2")).hasErrors()).isFalse();
        assertThat(validator.validate(tokenWithSid(null)).hasErrors()).isFalse();
    }

    private static Jwt tokenWithSid(String sid) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "HS256").subject("usr_1");
        if (sid != null) {
            builder.claim(AuthConstants.CLAIM_SESSION_ID, sid);
        }
        return builder.build();
    }
}
