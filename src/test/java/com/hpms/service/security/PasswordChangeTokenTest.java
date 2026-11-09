package com.hpms.service.security;

import com.hpms.dto.response.AuthTokenResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.repository.MedicalStaffRepository;
import com.hpms.repository.SessionRepository;
import com.hpms.service.IssuedTokens;
import com.hpms.util.AuthConstants;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The restricted access token handed to a user who still holds a temporary
 * password.
 */
class PasswordChangeTokenTest {

    private JwtTokenService jwtTokenService;
    private JwtDecoder decoder;
    private SessionTokenIssuer issuer;
    private MedicalStaffRepository staffRepository;

    @BeforeEach
    void setUp() {
        byte[] secret = new byte[48];
        new SecureRandom().nextBytes(secret);
        SecretKey key = new SecretKeySpec(secret, "HmacSHA256");
        // NimbusJwtDecoder checks exp against the real system clock, so tokens must be
        // issued with real time
        Clock clock = Clock.systemUTC();
        jwtTokenService = new JwtTokenService(new NimbusJwtEncoder(new ImmutableSecret<>(key)), clock);
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256)
                .jwtProcessorCustomizer(processor -> {
                }).build();
        staffRepository = mock(MedicalStaffRepository.class);
        when(staffRepository.findDepartmentCodesByAccountId("usr_1")).thenReturn(List.of("DEP_A"));
        issuer = new SessionTokenIssuer(mock(SessionRepository.class), staffRepository, jwtTokenService, clock);
    }

    private static UserAccount user(boolean mustChangePassword) {
        return UserAccount.builder().userId("usr_1").username("NV-26-0001").passwordHash("x")
                .role("DOCTOR").mustChangePassword(mustChangePassword).build();
    }

    @Test
    @DisplayName("The restricted token should look like an access token and add the password-change claim")
    void restrictedTokenCarriesTheClaim() {
        Jwt jwt = decoder
                .decode(jwtTokenService.issuePasswordChangeToken("usr_1", "DOCTOR", "ses_1", List.of("DEP_A")));

        assertThat(jwt.getClaimAsString(AuthConstants.CLAIM_TOKEN_TYPE)).isEqualTo(AuthConstants.TOKEN_TYPE_ACCESS);
        assertThat(jwt.getClaimAsString(AuthConstants.CLAIM_ROLE)).isEqualTo("DOCTOR");
        assertThat(jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID)).isEqualTo("ses_1");
        assertThat(jwt.<Boolean>getClaim(AuthConstants.CLAIM_PASSWORD_CHANGE_REQUIRED)).isTrue();
    }

    @Test
    @DisplayName("A normal access token should not carry the password-change claim")
    void normalTokenDoesNotCarryTheClaim() {
        Jwt jwt = decoder.decode(jwtTokenService.issueAccessToken("usr_1", "DOCTOR", "ses_1", List.of()));

        assertThat(jwt.hasClaim(AuthConstants.CLAIM_PASSWORD_CHANGE_REQUIRED)).isFalse();
    }

    @Test
    @DisplayName("A session for a user on a temporary password should get the restricted token and the flag")
    void issuerHandsOutTheRestrictedToken() {
        IssuedTokens tokens = issuer.issue(user(true), null);

        AuthTokenResponse body = tokens.body();
        assertThat(body.mustChangePassword()).isTrue();
        Jwt jwt = decoder.decode(body.accessToken());
        assertThat(jwt.<Boolean>getClaim(AuthConstants.CLAIM_PASSWORD_CHANGE_REQUIRED)).isTrue();
        assertThat(jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS)).containsExactly("DEP_A");
    }

    @Test
    @DisplayName("A session for any other user should get a normal token and no flag")
    void issuerHandsOutTheNormalToken() {
        IssuedTokens tokens = issuer.issue(user(false), null);

        assertThat(tokens.body().mustChangePassword()).isFalse();
        assertThat(decoder.decode(tokens.body().accessToken()).hasClaim(AuthConstants.CLAIM_PASSWORD_CHANGE_REQUIRED))
                .isFalse();
    }

    @Test
    @DisplayName("The flag should survive adding recovery codes to the response")
    void flagSurvivesRecoveryCodes() {
        IssuedTokens withCodes = issuer.issue(user(true), null).withRecoveryCodes(List.of("AAAAAAAAAA"));

        assertThat(withCodes.body().mustChangePassword()).isTrue();
        assertThat(withCodes.body().recoveryCodes()).containsExactly("AAAAAAAAAA");
    }
}
