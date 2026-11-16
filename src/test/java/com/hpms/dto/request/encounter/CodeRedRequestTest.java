package com.hpms.dto.request.encounter;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CodeRedRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<ConstraintViolation<CodeRedRequest>> check(String condition) {
        return validator.validate(new CodeRedRequest(condition));
    }

    @Test
    @DisplayName("A condition of 3 to 255 characters is valid")
    void acceptsACondition() {
        assertThat(check("Ngưng tim, ngưng thở tối khẩn")).isEmpty();
        assertThat(check("Sốc")).isEmpty();
        assertThat(check("x".repeat(255))).isEmpty();
    }

    @Test
    @DisplayName("A missing, empty or too short condition is refused")
    void refusesAMissingCondition() {
        for (String condition : new String[]{null, "", "   ", "ab", "  a  "}) {
            assertThat(check(condition)).isNotEmpty();
        }
    }

    @Test
    @DisplayName("A condition longer than 255 characters is refused")
    void refusesALongCondition() {
        assertThat(check("x".repeat(256))).isNotEmpty();
    }

    @Test
    @DisplayName("The edges are trimmed before the length is checked")
    void trimsTheCondition() {
        assertThat(new CodeRedRequest("  Hôn mê sâu  ").patientCondition()).isEqualTo("Hôn mê sâu");
        assertThat(check("  ab  ")).isNotEmpty();
    }
}
