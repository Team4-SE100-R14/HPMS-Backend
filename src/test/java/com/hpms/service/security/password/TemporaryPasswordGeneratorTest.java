package com.hpms.service.security.password;

import com.hpms.util.PasswordPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TemporaryPasswordGeneratorTest {

    private final TemporaryPasswordGenerator generator = new TemporaryPasswordGenerator();

    @Test
    @DisplayName("Every generated password should be 16 characters and satisfy the password policy")
    void alwaysSatisfiesThePolicy() {
        for (int i = 0; i < 2000; i++) {
            String password = generator.generate();

            assertThat(password).hasSize(TemporaryPasswordGenerator.LENGTH);
            assertThat(PasswordPolicy.isValid(password)).as(password).isTrue();
        }
    }

    @Test
    @DisplayName("Passwords should not repeat and should not use look-alike characters")
    void isRandomAndReadable() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String password = generator.generate();

            assertThat(seen.add(password)).as("duplicate password").isTrue();
            assertThat(password).doesNotContain("0", "O", "1", "l", "I");
        }
    }

    @Test
    @DisplayName("The mandatory characters should not always sit at the start")
    void isShuffled() {
        long startingWithUpper = 0;
        for (int i = 0; i < 1000; i++) {
            if (Character.isUpperCase(generator.generate().charAt(0))) {
                startingWithUpper++;
            }
        }

        // Unshuffled it would be 1000; shuffled it is around 24/16 of the time (about 38%)
        assertThat(startingWithUpper).isBetween(200L, 600L);
    }
}
