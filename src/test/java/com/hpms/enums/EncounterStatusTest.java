package com.hpms.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EncounterStatusTest {

    private static final String AUTO_LOCK_NOTE = "AUTO_LOCKED_24H_INACTIVITY";

    @Test
    @DisplayName("Only a completed visit with the note of the 24-hour job is reported as AUTO_LOCKED")
    void reportedStatus() {
        assertThat(EncounterStatus.reportedStatus("COMPLETED", AUTO_LOCK_NOTE)).isEqualTo("AUTO_LOCKED");
        assertThat(EncounterStatus.reportedStatus("COMPLETED", null)).isEqualTo("COMPLETED");
        assertThat(EncounterStatus.reportedStatus("COMPLETED", "another note")).isEqualTo("COMPLETED");
        assertThat(EncounterStatus.reportedStatus("IN_PROGRESS", null)).isEqualTo("IN_PROGRESS");
    }
}
