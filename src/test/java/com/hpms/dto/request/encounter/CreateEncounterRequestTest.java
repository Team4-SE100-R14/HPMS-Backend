package com.hpms.dto.request.encounter;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CreateEncounterRequestTest {

    private static final String REASON_TOO_SHORT = "Vui lòng nhập lý do khám (tối thiểu 3 ký tự).";

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<ConstraintViolation<CreateEncounterRequest>> check(String patientId, String reason, String acuity) {
        return validator.validate(new CreateEncounterRequest(patientId, reason, acuity));
    }

    @Test
    @DisplayName("A patient, a reason of 3 to 255 characters and one of the two classifications is valid")
    void acceptsAValidRequest() {
        assertThat(check("BN-26-0001", "Ho kéo dài", "NON_EMERGENCY")).isEmpty();
        assertThat(check("BN-26-0001", "Sốt", "EMERGENCY")).isEmpty();
        assertThat(check("BN-26-0001", "x".repeat(255), "EMERGENCY")).isEmpty();
    }

    @Test
    @DisplayName("An empty or too short reason gets the message of the use case")
    void refusesAShortReason() {
        for (String reason : new String[]{null, "", "   ", "ab", "  a  "}) {
            assertThat(check("BN-26-0001", reason, "EMERGENCY"))
                    .extracting(ConstraintViolation::getMessage)
                    .contains(REASON_TOO_SHORT);
        }
    }

    @Test
    @DisplayName("A reason longer than 255 characters is refused")
    void refusesALongReason() {
        assertThat(check("BN-26-0001", "x".repeat(256), "EMERGENCY")).isNotEmpty();
    }

    @Test
    @DisplayName("Only EMERGENCY and NON_EMERGENCY are accepted, and one of them is required")
    void refusesAnyOtherClassification() {
        assertThat(check("BN-26-0001", "Ho kéo dài", null)).isNotEmpty();
        assertThat(check("BN-26-0001", "Ho kéo dài", "")).isNotEmpty();
        assertThat(check("BN-26-0001", "Ho kéo dài", "URGENT")).isNotEmpty();
        assertThat(check("BN-26-0001", "Ho kéo dài", "emergency")).isNotEmpty();
    }

    @Test
    @DisplayName("A patient is required")
    void refusesAMissingPatient() {
        assertThat(check(null, "Ho kéo dài", "EMERGENCY")).isNotEmpty();
        assertThat(check("  ", "Ho kéo dài", "EMERGENCY")).isNotEmpty();
    }

    @Test
    @DisplayName("The edges of the text are trimmed before it is validated or stored")
    void trimsTheEdges() {
        CreateEncounterRequest request = new CreateEncounterRequest(" BN-26-0001 ", "  Ho kéo dài  ", "EMERGENCY");

        assertThat(request.patientId()).isEqualTo("BN-26-0001");
        assertThat(request.chiefComplaint()).isEqualTo("Ho kéo dài");
    }
}
