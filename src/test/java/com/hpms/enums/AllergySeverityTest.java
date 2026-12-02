package com.hpms.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AllergySeverityTest {

    @Test
    @DisplayName("Ranks the severities with anaphylaxis first, then severe, moderate, and mild")
    void ranksInOrder() {
        assertThat(AllergySeverity.rankOf("ANAPHYLAXIS")).isEqualTo(0);
        assertThat(AllergySeverity.rankOf("SEVERE")).isEqualTo(1);
        assertThat(AllergySeverity.rankOf("MODERATE")).isEqualTo(2);
        assertThat(AllergySeverity.rankOf("MILD")).isEqualTo(3);
    }

    @Test
    @DisplayName("Unknown or null severities are ranked after all known severities")
    void unknownRankedLast() {
        assertThat(AllergySeverity.rankOf("UNKNOWN")).isEqualTo(4);
        assertThat(AllergySeverity.rankOf("")).isEqualTo(4);
        assertThat(AllergySeverity.rankOf(null)).isEqualTo(4);
    }

    @Test
    @DisplayName("Matches severity names case-insensitively")
    void isMatches() {
        assertThat(AllergySeverity.ANAPHYLAXIS.is("ANAPHYLAXIS")).isTrue();
        assertThat(AllergySeverity.ANAPHYLAXIS.is("anaphylaxis")).isTrue();
        assertThat(AllergySeverity.ANAPHYLAXIS.is("SEVERE")).isFalse();
        assertThat(AllergySeverity.ANAPHYLAXIS.is(null)).isFalse();
    }
}
