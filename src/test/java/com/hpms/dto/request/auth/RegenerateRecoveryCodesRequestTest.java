package com.hpms.dto.request.auth;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RegenerateRecoveryCodesRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private boolean valid(String password, String code, String recoveryCode) {
        return validator.validate(new RegenerateRecoveryCodesRequest(password, code, recoveryCode)).isEmpty();
    }

    @Test
    @DisplayName("Should accept the password with either a 6-digit code or a 10-character recovery code")
    void acceptsEitherSecondFactor() {
        assertThat(valid("Password@123", "123456", null)).isTrue();
        assertThat(valid("Password@123", null, "ABCDE23456")).isTrue();
        assertThat(valid("Password@123", null, " abcde23456 ")).isTrue();
    }

    @Test
    @DisplayName("Should require exactly one second factor")
    void requiresExactlyOneSecondFactor() {
        assertThat(valid("Password@123", null, null)).isFalse();
        assertThat(valid("Password@123", "123456", "ABCDE23456")).isFalse();
    }

    @Test
    @DisplayName("Should reject a missing password and malformed codes")
    void rejectsMalformedInput() {
        assertThat(valid("", "123456", null)).isFalse();
        assertThat(valid(null, "123456", null)).isFalse();
        assertThat(valid("Password@123", "12ab56", null)).isFalse();
        assertThat(valid("Password@123", "12345", null)).isFalse();
        assertThat(valid("Password@123", null, "ABCDE2345")).isFalse();
        assertThat(valid("Password@123", null, "ABCDE-23456")).isFalse();
    }

    @Test
    @DisplayName("Should not print the password or the codes")
    void toStringHidesSecrets() {
        String text = new RegenerateRecoveryCodesRequest("Password@123", "123456", null).toString();

        assertThat(text).doesNotContain("Password@123").doesNotContain("123456");
    }
}
