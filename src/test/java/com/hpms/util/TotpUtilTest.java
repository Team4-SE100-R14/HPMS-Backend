package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class TotpUtilTest {

    /** RFC 6238 Appendix B shared secret ("12345678901234567890") for SHA-1. */
    private static final String RFC_SECRET = Base32.encode("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    @Test
    @DisplayName("Should match RFC 6238 SHA-1 test vectors (last 6 digits)")
    void shouldMatchRfc6238Vectors() {
        assertThat(TotpUtil.generateCode(RFC_SECRET, 59L)).isEqualTo("287082");
        assertThat(TotpUtil.generateCode(RFC_SECRET, 1111111109L)).isEqualTo("081804");
        assertThat(TotpUtil.generateCode(RFC_SECRET, 1111111111L)).isEqualTo("050471");
        assertThat(TotpUtil.generateCode(RFC_SECRET, 1234567890L)).isEqualTo("005924");
        assertThat(TotpUtil.generateCode(RFC_SECRET, 2000000000L)).isEqualTo("279037");
        assertThat(TotpUtil.generateCode(RFC_SECRET, 20000000000L)).isEqualTo("353130");
    }

    @Test
    @DisplayName("Should accept codes within one 30-second step of drift and reject beyond")
    void shouldToleratePlusMinusOneStep() {
        long now = 1_700_000_010L;
        String previous = TotpUtil.generateCode(RFC_SECRET, now - 30);
        String current = TotpUtil.generateCode(RFC_SECRET, now);
        String next = TotpUtil.generateCode(RFC_SECRET, now + 30);
        String twoStepsOld = TotpUtil.generateCode(RFC_SECRET, now - 60);

        assertThat(TotpUtil.verify(RFC_SECRET, previous, now)).isTrue();
        assertThat(TotpUtil.verify(RFC_SECRET, current, now)).isTrue();
        assertThat(TotpUtil.verify(RFC_SECRET, next, now)).isTrue();
        assertThat(TotpUtil.verify(RFC_SECRET, twoStepsOld, now)).isFalse();
    }

    @Test
    @DisplayName("Should reject malformed codes")
    void shouldRejectMalformedCodes() {
        assertThat(TotpUtil.verify(RFC_SECRET, null, 59L)).isFalse();
        assertThat(TotpUtil.verify(RFC_SECRET, "12345", 59L)).isFalse();
        assertThat(TotpUtil.verify(RFC_SECRET, "1234567", 59L)).isFalse();
        assertThat(TotpUtil.verify(RFC_SECRET, "000000", 59L)).isFalse();
    }

    @Test
    @DisplayName("Should generate a 32-character Base32 secret that round-trips")
    void shouldGenerateBase32Secret() {
        String secret = TotpUtil.generateSecret();

        assertThat(secret).hasSize(32).matches("[A-Z2-7]+");
        assertThat(Base32.encode(Base32.decode(secret))).isEqualTo(secret);
        assertThat(TotpUtil.generateSecret()).isNotEqualTo(secret);
    }

    @Test
    @DisplayName("Should build an otpauth URI with encoded label and parameters")
    void shouldBuildOtpAuthUri() {
        String uri = TotpUtil.buildOtpAuthUri("HPMS", "doctor john", "ABCDEFGH");

        assertThat(uri).isEqualTo(
                "otpauth://totp/HPMS:doctor%20john?secret=ABCDEFGH&issuer=HPMS&algorithm=SHA1&digits=6&period=30");
    }
}
