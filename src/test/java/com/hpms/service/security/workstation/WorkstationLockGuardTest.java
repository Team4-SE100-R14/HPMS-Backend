package com.hpms.service.security.workstation;

import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.auth.SessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link WorkstationLockGuard}: the cache answers first, the session row answers otherwise.
 */
@ExtendWith(MockitoExtension.class)
class WorkstationLockGuardTest {

    private static final String SESSION_ID = "ses_1";

    @Mock private WorkstationLockCache cache;
    @Mock private SessionRepository sessionRepository;

    private WorkstationLockGuard guard;

    /** Builds the guard over mocked cache and repository. */
    @BeforeEach
    void setUp() {
        guard = new WorkstationLockGuard(cache, sessionRepository);
    }

    /** Verifies a cached answer is used without touching the database. */
    @Test
    @DisplayName("Uses the cached state when the cache has it")
    void shouldAnswerFromCache() {
        when(cache.find(SESSION_ID)).thenReturn(Optional.of(true));

        assertThat(guard.isLocked(SESSION_ID)).isTrue();
        verifyNoInteractions(sessionRepository);
    }

    /** Verifies a Redis outage (empty answer) falls back to the session row and still reports the lock. */
    @Test
    @DisplayName("Still reports a locked session when Redis is down, by reading the session row")
    void shouldReadDatabaseWhenCacheUnavailable() {
        when(cache.find(SESSION_ID)).thenReturn(Optional.empty());
        when(sessionRepository.findWorkstationLockedAtById(SESSION_ID))
                .thenReturn(Optional.of(Instant.parse("2026-12-13T10:00:00Z")));

        assertThat(guard.isLocked(SESSION_ID)).isTrue();
        verify(cache).put(SESSION_ID, true);
    }

    /** Verifies an unlocked row is reported as unlocked and cached. */
    @Test
    @DisplayName("Reports an unlocked session from the database and caches it")
    void shouldReportUnlockedFromDatabase() {
        when(cache.find(SESSION_ID)).thenReturn(Optional.empty());
        when(sessionRepository.findWorkstationLockedAtById(SESSION_ID)).thenReturn(Optional.empty());

        assertThat(guard.isLocked(SESSION_ID)).isFalse();
        verify(cache).put(SESSION_ID, false);
    }

    /** Verifies the guard fails closed when neither Redis nor the database can answer. */
    @Test
    @DisplayName("Throws AUTH_019 instead of answering unlocked when the database is also unreachable")
    void shouldFailClosedWhenDatabaseUnavailable() {
        when(cache.find(SESSION_ID)).thenReturn(Optional.empty());
        when(sessionRepository.findWorkstationLockedAtById(SESSION_ID))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        assertThatThrownBy(() -> guard.isLocked(SESSION_ID))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_LOCK_UNAVAILABLE.code()));
        verify(cache, never()).put(SESSION_ID, false);
    }

    /** Verifies the cache is written at once when no transaction is running. */
    @Test
    @DisplayName("Writes the cache immediately outside a transaction")
    void shouldRememberImmediatelyWithoutTransaction() {
        guard.rememberAfterCommit(SESSION_ID, true);

        verify(cache).put(SESSION_ID, true);
    }
}
