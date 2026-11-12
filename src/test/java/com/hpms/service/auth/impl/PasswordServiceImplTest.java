package com.hpms.service.auth.impl;

import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.auth.SessionService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.lockout.LoginAttemptTracker;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PasswordServiceImplTest {

    private static final String CURRENT = "Temp@Pass123";
    private static final String NEW = "Brand#New456";

    @Mock private UserAccountRepository userRepository;
    @Mock private SessionService sessionService;
    @Mock private AccountAuditRecorder audit;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private LoginAttemptTracker attempts;
    private PasswordServiceImpl service;
    private UserAccount user;

    @BeforeEach
    void setUp() {
        attempts = new LoginAttemptTracker(new MutableClock(Instant.parse("2026-11-04T08:00:00Z")));
        service = new PasswordServiceImpl(userRepository, encoder, attempts, sessionService, audit);
        user = UserAccount.builder().userId("usr_1").username("NV-26-0001").passwordHash(encoder.encode(CURRENT))
                .role("DOCTOR").isActive(true).mustChangePassword(true).build();
        when(userRepository.findById("usr_1")).thenReturn(Optional.of(user));
    }

    private static void assertCode(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("Should replace the password, clear the flag, end every session and audit without the passwords")
    void changesThePassword() {
        service.changePassword("usr_1", CURRENT, NEW);

        assertThat(encoder.matches(NEW, user.getPasswordHash())).isTrue();
        assertThat(encoder.matches(CURRENT, user.getPasswordHash())).isFalse();
        assertThat(user.getMustChangePassword()).isFalse();
        verify(userRepository).save(user);
        verify(sessionService).endAllSessions("usr_1");

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_1"), eq("UPDATE"), eq("auth.password.change"), eq("usr_1"), diff.capture());
        assertThat(diff.getValue()).doesNotContain(CURRENT, NEW);
    }

    @Test
    @DisplayName("A wrong current password should be refused, counted and audited, and change nothing")
    void wrongCurrentPassword() {
        String hashBefore = user.getPasswordHash();

        assertCode(() -> service.changePassword("usr_1", "Wrong@Pass999", NEW), "AUTH_012");

        assertThat(user.getPasswordHash()).isEqualTo(hashBefore);
        assertThat(user.getMustChangePassword()).isTrue();
        verify(audit).recordRefusal(eq("usr_1"), eq("UPDATE"), eq("auth.password.change"), eq("usr_1"), anyString());
        verify(sessionService, never()).endAllSessions(anyString());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Repeated wrong current passwords should lock the account, and a locked account is not even checked")
    void repeatedFailuresLock() {
        for (int i = 0; i < 4; i++) {
            assertCode(() -> service.changePassword("usr_1", "Wrong@Pass999", NEW), "AUTH_012");
        }
        assertCode(() -> service.changePassword("usr_1", "Wrong@Pass999", NEW), "AUTH_002");

        // Even the right password is refused while locked
        assertCode(() -> service.changePassword("usr_1", CURRENT, NEW), "AUTH_002");
        assertThat(encoder.matches(CURRENT, user.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("A successful change should clear earlier failed attempts")
    void successResetsTheCounter() {
        assertCode(() -> service.changePassword("usr_1", "Wrong@Pass999", NEW), "AUTH_012");
        service.changePassword("usr_1", CURRENT, NEW);

        for (int i = 0; i < 4; i++) {
            assertCode(() -> service.changePassword("usr_1", "Wrong@Pass999", "Another#One789"), "AUTH_012");
        }
        assertThat(attempts.isLocked("usr_1")).isFalse();
    }

    @Test
    @DisplayName("A new password equal to the current one should be refused without counting as a failure")
    void newPasswordMustDiffer() {
        assertCode(() -> service.changePassword("usr_1", CURRENT, CURRENT), "AUTH_013");

        assertThat(user.getMustChangePassword()).isTrue();
        verify(sessionService, never()).endAllSessions(anyString());
        assertThat(attempts.isLocked("usr_1")).isFalse();
    }

    @Test
    @DisplayName("A disabled or unknown account should be refused before any password is checked")
    void disabledAndUnknownAccounts() {
        user.setIsActive(false);
        assertCode(() -> service.changePassword("usr_1", CURRENT, NEW), "AUTH_003");

        when(userRepository.findById("usr_gone")).thenReturn(Optional.empty());
        assertCode(() -> service.changePassword("usr_gone", CURRENT, NEW), "SYS_008");

        verifyNoInteractions(sessionService);
    }
}
