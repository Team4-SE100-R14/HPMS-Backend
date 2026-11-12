package com.hpms.service.security.token;

import com.hpms.constant.AuthConstants;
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
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JwtTokenServiceTest {

    private JwtTokenService service;
    private JwtDecoder decoder;

    @BeforeEach
    void setUp() {
        SecretKey key = new SecretKeySpec(
                "test-only-jwt-secret-change-me-0123456789".getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        service = new JwtTokenService(new NimbusJwtEncoder(new ImmutableSecret<>(key)), Clock.systemUTC());
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Test
    @DisplayName("Access token should carry role, session id and department codes")
    void accessTokenShouldCarryRoleSessionAndDepartments() {
        String token = service.issueAccessToken("usr_doctor_001", "DOCTOR", "ses_abc",
                List.of("DEP_EMERGENCY", "DEP_OUTPATIENT"));

        Jwt jwt = decoder.decode(token);

        assertThat(jwt.getClaimAsString("iss")).isEqualTo(AuthConstants.JWT_ISSUER);
        assertThat(jwt.getSubject()).isEqualTo("usr_doctor_001");
        assertThat(jwt.getClaimAsString(AuthConstants.CLAIM_TOKEN_TYPE)).isEqualTo("access");
        assertThat(jwt.getClaimAsString(AuthConstants.CLAIM_ROLE)).isEqualTo("DOCTOR");
        assertThat(jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID)).isEqualTo("ses_abc");
        assertThat(jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS))
                .containsExactly("DEP_EMERGENCY", "DEP_OUTPATIENT");
        assertThat(jwt.getId()).isNotBlank();
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()))
                .isEqualTo(AuthConstants.ACCESS_TOKEN_TTL);
    }

    @Test
    @DisplayName("Every access token should get its own jti")
    void everyAccessTokenShouldHaveItsOwnJti() {
        String first = decoder.decode(service.issueAccessToken("usr_1", "NURSE", "ses_1", List.of())).getId();
        String second = decoder.decode(service.issueAccessToken("usr_1", "NURSE", "ses_1", List.of())).getId();

        assertThat(first).isNotBlank().isNotEqualTo(second);
    }

    @Test
    @DisplayName("Department claim should be an empty list, not missing, when the user has no department")
    void departmentClaimShouldBeEmptyListForPatients() {
        Jwt jwt = decoder.decode(service.issueAccessToken("usr_patient_001", "PATIENT", "ses_2", List.of()));

        assertThat(jwt.hasClaim(AuthConstants.CLAIM_DEPARTMENT_IDS)).isTrue();
        assertThat(jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS)).isEmpty();
    }

    @Test
    @DisplayName("MFA-pending token should keep the MFA session id as jti and carry no role, sid or departments")
    void mfaPendingTokenShouldStayMinimal() {
        Jwt jwt = decoder.decode(service.issueMfaPendingToken("usr_doctor_001", "mfa-session-1"));

        assertThat(jwt.getId()).isEqualTo("mfa-session-1");
        assertThat(jwt.getClaimAsString(AuthConstants.CLAIM_TOKEN_TYPE)).isEqualTo("mfa_pending");
        assertThat(jwt.hasClaim(AuthConstants.CLAIM_ROLE)).isFalse();
        assertThat(jwt.hasClaim(AuthConstants.CLAIM_SESSION_ID)).isFalse();
        assertThat(jwt.hasClaim(AuthConstants.CLAIM_DEPARTMENT_IDS)).isFalse();
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()))
                .isEqualTo(AuthConstants.MFA_SESSION_TTL);
    }
}
