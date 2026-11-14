package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextUtilTest {

    @Test
    @DisplayName("blankToNull should trim text and turn null or blank into null")
    void blankToNull() {
        assertThat(TextUtil.blankToNull("  abc ")).isEqualTo("abc");
        assertThat(TextUtil.blankToNull("")).isNull();
        assertThat(TextUtil.blankToNull("   \t")).isNull();
        assertThat(TextUtil.blankToNull(null)).isNull();
    }

    @Test
    @DisplayName("collapseWhitespace should trim and join runs of whitespace into one space")
    void collapseWhitespace() {
        assertThat(TextUtil.collapseWhitespace("  Lê   Văn \t Tám ")).isEqualTo("Lê Văn Tám");
        assertThat(TextUtil.collapseWhitespace("   ")).isNull();
        assertThat(TextUtil.collapseWhitespace(null)).isNull();
    }

    @Test
    @DisplayName("normalizeCode should trim and upper-case regardless of the default locale")
    void normalizeCode() {
        java.util.Locale previous = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"));
            assertThat(TextUtil.normalizeCode(" dn479095000005 ")).isEqualTo("DN479095000005");
            assertThat(TextUtil.normalizeCode("id1")).isEqualTo("ID1");
        } finally {
            java.util.Locale.setDefault(previous);
        }
        assertThat(TextUtil.normalizeCode(" ")).isNull();
        assertThat(TextUtil.normalizeCode(null)).isNull();
    }
}
