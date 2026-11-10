package com.hpms.service.security.token;

import com.hpms.constant.AuthConstants;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.support.MutableClock;
import com.hpms.util.SecretTokenUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SessionTokenIssuerTest {

    @Mock private SessionRepository sessionRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private JwtTokenService jwtTokenService;

    private MutableClock clock;
    private SessionTokenIssuer issuer;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        issuer = new SessionTokenIssuer(sessionRepository, medicalStaffRepository, jwtTokenService, clock);
        when(jwtTokenService.issueAccessToken(anyString(), anyString(), anyString(), anyList()))
                .thenReturn("access-token");
    }

    private static UserAccount user(String role) {
        return UserAccount.builder().userId("usr_1").username("someone").passwordHash("x").role(role).build();
    }

    private Session savedSession() {
        ArgumentCaptor<Session> captor = ArgumentCaptor.forClass(Session.class);
        verify(sessionRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("A login without a family should start one named after the new session")
    void newFamilyIsNamedAfterTheSession() {
        issuer.issue(user("DOCTOR"), null);

        Session session = savedSession();
        assertThat(session.getId()).startsWith("ses_");
        assertThat(session.getFamilyId()).isEqualTo(session.getId());
        assertThat(session.getRotatedAt()).isNull();
        assertThat(session.getCreatedAt()).isEqualTo(clock.instant());
        assertThat(session.getExpiredAt()).isEqualTo(clock.instant().plus(AuthConstants.REFRESH_TOKEN_TTL));
    }

    @Test
    @DisplayName("A refresh should keep the family it is rotated from")
    void existingFamilyIsKept() {
        issuer.issue(user("DOCTOR"), "ses_first");

        assertThat(savedSession().getFamilyId()).isEqualTo("ses_first");
    }

    @Test
    @DisplayName("Should store only the hash of the refresh token and hand the raw token back")
    void refreshTokenIsStoredHashed() {
        IssuedTokens tokens = issuer.issue(user("DOCTOR"), null);

        assertThat(savedSession().getRefreshToken())
                .isEqualTo(SecretTokenUtil.sha256Hex(tokens.refreshToken()))
                .isNotEqualTo(tokens.refreshToken());
        assertThat(tokens.refreshTtl()).isEqualTo(AuthConstants.REFRESH_TOKEN_TTL);
    }

    @Test
    @DisplayName("Should save the session before signing so the token can reference its id")
    void sessionIsSavedBeforeTheTokenIsSigned() {
        issuer.issue(user("DOCTOR"), null);
        Session session = savedSession();

        InOrder order = inOrder(sessionRepository, jwtTokenService);
        order.verify(sessionRepository).save(session);
        order.verify(jwtTokenService).issueAccessToken(eq("usr_1"), eq("DOCTOR"), eq(session.getId()), anyList());
    }

    @Test
    @DisplayName("Staff tokens should carry their departments")
    void staffTokensCarryDepartments() {
        when(medicalStaffRepository.findDepartmentCodesByAccountId("usr_1")).thenReturn(List.of("DEP_LABORATORY"));

        issuer.issue(user("PARACLINICAL_TECHNICIAN"), null);

        verify(jwtTokenService).issueAccessToken(eq("usr_1"), eq("PARACLINICAL_TECHNICIAN"), anyString(),
                eq(List.of("DEP_LABORATORY")));
    }

    @Test
    @DisplayName("Patients should get an empty list without any department query")
    void patientsGetNoDepartments() {
        issuer.issue(user("PATIENT"), null);

        verify(medicalStaffRepository, never()).findDepartmentCodesByAccountId(anyString());
        verify(jwtTokenService).issueAccessToken(eq("usr_1"), eq("PATIENT"), anyString(), eq(List.of()));
    }

    @Test
    @DisplayName("Response body should describe the access token and carry no recovery codes")
    void responseBody() {
        IssuedTokens tokens = issuer.issue(user("ADMIN"), null);

        assertThat(tokens.body().accessToken()).isEqualTo("access-token");
        assertThat(tokens.body().tokenType()).isEqualTo("Bearer");
        assertThat(tokens.body().expiresInSeconds()).isEqualTo(900);
        assertThat(tokens.body().role()).isEqualTo("ADMIN");
        assertThat(tokens.body().recoveryCodes()).isNull();
    }
}
