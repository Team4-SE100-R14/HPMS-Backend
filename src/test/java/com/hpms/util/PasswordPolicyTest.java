package com.hpms.util;

import com.hpms.validation.StrongPassword;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"Password@123", "aA1!aaaa", "Zz9#Zz9#Zz9#", "Mật-khẩu-9!", "Đ1!abcde", "A b1!cdefg"})
    @DisplayName("Should accept passwords with 8 or more characters including upper, lower, digit and special")
    void acceptsStrongPasswords(String password) {
        assertThat(PasswordPolicy.isValid(password)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Aa1!aaa",          // 7 characters
            "password@123",     // no uppercase
            "PASSWORD@123",     // no lowercase
            "Password@abc",     // no digit
            "Password1234",     // no special character
            "Password 1234",    // a space is not a special character
            "Mậtkhẩu123",       // letters (even non-ASCII) are not special characters
            "",
            "        "
    })
    @DisplayName("Should reject passwords that miss a length or character-class requirement")
    void rejectsWeakPasswords(String password) {
        assertThat(PasswordPolicy.isValid(password)).isFalse();
    }

    @Test
    @DisplayName("Should reject null and passwords longer than the upper bound")
    void rejectsNullAndOversized() {
        assertThat(PasswordPolicy.isValid(null)).isFalse();
        assertThat(PasswordPolicy.isValid("Aa1!" + "a".repeat(PasswordPolicy.MAX_LENGTH))).isFalse();
        assertThat(PasswordPolicy.isValid("Aa1!" + "a".repeat(PasswordPolicy.MAX_LENGTH - 4))).isTrue();
    }

    private record Form(@StrongPassword String password) {
    }

    @Test
    @DisplayName("The bean-validation constraint should apply the policy, and leave null to @NotNull")
    void constraintAppliesThePolicy() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(new Form("Password@123"))).isEmpty();
            assertThat(validator.validate(new Form(null))).isEmpty();
            assertThat(validator.validate(new Form("weak"))).singleElement().satisfies(violation ->
                    assertThat(violation.getMessage()).isEqualTo(PasswordPolicy.REQUIREMENTS_MESSAGE));
        }
    }
}
