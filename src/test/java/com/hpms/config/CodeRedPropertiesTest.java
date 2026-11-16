package com.hpms.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeRedPropertiesTest {

    @Test
    @DisplayName("A time to enter the identity and a shorter time to be reminded in advance are accepted")
    void acceptsConsistentValues() {
        CodeRedProperties properties = new CodeRedProperties(Duration.ofHours(12), Duration.ofHours(1));

        assertThat(properties.identityTtl()).isEqualTo(Duration.ofHours(12));
        assertThat(properties.reminderBefore()).isEqualTo(Duration.ofHours(1));
    }

    @Test
    @DisplayName("A time of zero or less is refused, so a misconfigured node does not start")
    void refusesANonPositiveTime() {
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ZERO, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ofHours(1), Duration.ZERO))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ofHours(1), Duration.ofMinutes(-5)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("The reminder must come before the due time, not at or after it")
    void theReminderComesBeforeTheDueTime() {
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ofHours(1), Duration.ofHours(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CodeRedProperties(Duration.ofHours(1), Duration.ofHours(2)))
                .isInstanceOf(IllegalStateException.class);
    }
}
