package com.hpms.service.security.workstation.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link InMemoryWorkstationLockCache}.
 */
class InMemoryWorkstationLockCacheTest {

    private MutableClock clock;
    private InMemoryWorkstationLockCache cache;

    /** Builds the cache on a clock the test can move. */
    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
        cache = new InMemoryWorkstationLockCache(clock);
    }

    /** Verifies a stored state is returned until it expires. */
    @Test
    @DisplayName("Returns the state until the cache TTL passes, then a miss")
    void shouldExpireAfterTtl() {
        cache.put("ses_1", true);
        assertThat(cache.find("ses_1")).contains(true);

        clock.advance(AuthConstants.WORKSTATION_LOCK_CACHE_TTL);

        assertThat(cache.find("ses_1")).isEmpty();
    }

    /** Verifies a newer state replaces the older one. */
    @Test
    @DisplayName("Overwrites the previous state of the session")
    void shouldOverwriteState() {
        cache.put("ses_1", true);
        cache.put("ses_1", false);

        assertThat(cache.find("ses_1")).contains(false);
        assertThat(cache.find("ses_2")).isEmpty();
    }

    /** Verifies a state read from the database never replaces a live one, but does replace an expired one. */
    @Test
    @DisplayName("Keeps the live state on putIfAbsent and replaces an expired one")
    void shouldOnlyFillMissingState() {
        cache.put("ses_1", true);
        cache.putIfAbsent("ses_1", false);
        assertThat(cache.find("ses_1")).contains(true);

        clock.advance(AuthConstants.WORKSTATION_LOCK_CACHE_TTL);
        cache.putIfAbsent("ses_1", false);

        assertThat(cache.find("ses_1")).contains(false);
    }
}
