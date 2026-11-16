package com.hpms.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeRedPropertiesTest {

    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration HALF_HOUR = Duration.ofMinutes(30);

    @Test
    @DisplayName("A time to enter the identity, a shorter time to be reminded in advance and a scan interval within it are accepted")
    void acceptsConsistentValues() {
        CodeRedProperties properties = new CodeRedProperties(Duration.ofHours(12), HOUR, HALF_HOUR);

        assertThat(properties.identityTtl()).isEqualTo(Duration.ofHours(12));
        assertThat(properties.reminderBefore()).isEqualTo(HOUR);
        assertThat(properties.checkInterval()).isEqualTo(HALF_HOUR);
    }

    @Test
    @DisplayName("A time of zero or less is refused, so a misconfigured node does not start")
    void refusesANonPositiveTime() {
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ZERO, Duration.ofMinutes(1), Duration.ofSeconds(30)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(HOUR, Duration.ZERO, Duration.ZERO))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(HOUR, Duration.ofMinutes(-5), Duration.ofMinutes(-10)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ofHours(12), HOUR, Duration.ZERO))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ofHours(12), HOUR, Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("The reminder must come before the due time, not at or after it")
    void theReminderComesBeforeTheDueTime() {
        assertThatThrownBy(() -> new CodeRedProperties(HOUR, HOUR, HALF_HOUR))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(HOUR, Duration.ofHours(2), HALF_HOUR))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("The scan interval may equal the reminder time but not exceed it, or a visit could be reminded about too late")
    void theScanIntervalLeavesTimeToAct() {
        assertThat(new CodeRedProperties(Duration.ofHours(12), HOUR, HOUR).checkInterval()).isEqualTo(HOUR);

        assertThatThrownBy(() -> new CodeRedProperties(Duration.ofHours(12), HOUR, Duration.ofMinutes(61)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("check-interval");
        // an hourly scan needs a longer margin, as the reviewer pointed out
        assertThat(new CodeRedProperties(Duration.ofHours(12), Duration.ofHours(2), HOUR).reminderBefore())
                .isEqualTo(Duration.ofHours(2));
    }
}
