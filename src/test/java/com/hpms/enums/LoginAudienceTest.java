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
    @DisplayName("A patient is locked after 5 failures and a member of the staff after 10")
    void allowances() {
        assertThat(LoginAudience.PATIENT.maxFailedAttempts()).isEqualTo(5);
        assertThat(LoginAudience.STAFF.maxFailedAttempts()).isEqualTo(10);
    }

    @Test
    @DisplayName("The group of an account follows its role: patients, and every other role is staff")
    void groupOfRole() {
        assertThat(LoginAudience.ofRole("PATIENT")).isEqualTo(LoginAudience.PATIENT);
        for (String role : new String[]{"ADMIN", "DOCTOR", "NURSE", "PARACLINICAL_TECHNICIAN", "RECEPTIONIST"}) {
            assertThat(LoginAudience.ofRole(role)).as(role).isEqualTo(LoginAudience.STAFF);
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
