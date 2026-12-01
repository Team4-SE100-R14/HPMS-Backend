package com.hpms.dto.request.prescription;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LockPrescriptionRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("Surrounding whitespace is trimmed before validation, and blank text means no justification")
    void trimsTheJustification() {
        assertThat(new LockPrescriptionRequest("  Theo dõi sát chức năng gan  ").clinicalJustification())
                .isEqualTo("Theo dõi sát chức năng gan");
        assertThat(new LockPrescriptionRequest("     ").clinicalJustification()).isNull();
        assertThat(new LockPrescriptionRequest("").clinicalJustification()).isNull();
        assertThat(new LockPrescriptionRequest(null).clinicalJustification()).isNull();
    }

    @Test
    @DisplayName("1000 characters wrapped in whitespace are accepted: the limit applies to the trimmed text")
    void limitAppliesToTrimmedText() {
        String padded = "   " + "x".repeat(1000) + "   ";

        assertThat(validator.validate(new LockPrescriptionRequest(padded))).isEmpty();
    }

    @Test
    @DisplayName("More than 1000 characters once trimmed are refused")
    void refusesTooLongJustification() {
        assertThat(validator.validate(new LockPrescriptionRequest("x".repeat(1001)))).isNotEmpty();
    }

    @Test
    @DisplayName("No justification at all is valid: it is only required when the check warned")
    void justificationIsOptional() {
        assertThat(validator.validate(new LockPrescriptionRequest(null))).isEmpty();
    }
}
