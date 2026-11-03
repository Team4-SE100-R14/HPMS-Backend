package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SecretTokenUtilTest {

    @Test
    @DisplayName("Should generate 8 unique 10-character alphanumeric recovery codes")
    void shouldGenerateRecoveryCodes() {
        List<String> codes = SecretTokenUtil.generateRecoveryCodes(8, 10);

        assertThat(codes).hasSize(8).allMatch(code -> code.matches("[A-Z2-9]{10}"));
        assertThat(new HashSet<>(codes)).hasSize(8);
    }

    @Test
    @DisplayName("Should hash deterministically with SHA-256 and normalize recovery input")
    void shouldHashAndNormalize() {
        assertThat(SecretTokenUtil.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(SecretTokenUtil.normalizeRecoveryCode("  ab12cd34ef ")).isEqualTo("AB12CD34EF");
    }

    @Test
    @DisplayName("Should generate distinct URL-safe refresh tokens")
    void shouldGenerateRefreshTokens() {
        String first = SecretTokenUtil.generateRefreshToken();

        assertThat(first).matches("[A-Za-z0-9_-]{43}");
        assertThat(SecretTokenUtil.generateRefreshToken()).isNotEqualTo(first);
    }
}
