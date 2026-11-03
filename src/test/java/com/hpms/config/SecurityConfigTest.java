package com.hpms.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigTest {

    private final SecurityConfig securityConfig = new SecurityConfig();

    @Test
    @DisplayName("Should hash new passwords with Argon2id")
    void shouldConfigurePasswordEncoder() {
        PasswordEncoder encoder = securityConfig.passwordEncoder();
        assertThat(encoder).isNotNull();

        String rawPassword = "SecurePassword123!";
        String encoded = encoder.encode(rawPassword);

        assertThat(encoded).isNotEqualTo(rawPassword).startsWith("{argon2}");
        assertThat(encoder.matches(rawPassword, encoded)).isTrue();
        assertThat(encoder.matches("WrongPassword123!", encoded)).isFalse();
    }

    @Test
    @DisplayName("Should still verify seeded BCrypt hashes that carry no {id} prefix")
    void shouldVerifyLegacyBcryptHash() {
        PasswordEncoder encoder = securityConfig.passwordEncoder();
        String seedHash = "$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.";

        assertThat(encoder.matches("Password@123", seedHash)).isTrue();
        assertThat(encoder.matches("Password@124", seedHash)).isFalse();
    }
}
