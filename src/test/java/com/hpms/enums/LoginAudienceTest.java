package com.hpms.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAudienceTest {

    @Test
    @DisplayName("The staff route accepts every role of the staff and refuses a patient")
    void staffRoute() {
        for (String role : new String[]{"ADMIN", "DOCTOR", "NURSE", "PARACLINICAL_TECHNICIAN", "RECEPTIONIST"}) {
            assertThat(LoginAudience.STAFF.accepts(role)).as(role).isTrue();
        }
        assertThat(LoginAudience.STAFF.accepts("PATIENT")).isFalse();
    }

    @Test
    @DisplayName("The patient route accepts a patient and refuses every role of the staff")
    void patientRoute() {
        assertThat(LoginAudience.PATIENT.accepts("PATIENT")).isTrue();
        for (String role : new String[]{"ADMIN", "DOCTOR", "NURSE", "PARACLINICAL_TECHNICIAN", "RECEPTIONIST"}) {
            assertThat(LoginAudience.PATIENT.accepts(role)).as(role).isFalse();
        }
    }

    @Test
    @DisplayName("A role that is missing or unknown is accepted by neither route")
    void unknownRole() {
        for (LoginAudience audience : LoginAudience.values()) {
            assertThat(audience.accepts(null)).isFalse();
            assertThat(audience.accepts("")).isFalse();
            assertThat(audience.accepts("JANITOR")).isFalse();
            assertThat(audience.accepts("patient")).isFalse();
        }
    }
}
