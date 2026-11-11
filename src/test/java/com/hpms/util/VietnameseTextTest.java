package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;

import static org.assertj.core.api.Assertions.assertThat;

class VietnameseTextTest {

    @Test
    @DisplayName("Tone marks and the stroked d should be removed and the text lower-cased")
    void removesAccents() {
        assertThat(VietnameseText.toSearchForm("Nguyễn Văn Đạt")).isEqualTo("nguyen van dat");
        assertThat(VietnameseText.toSearchForm("ĐẶNG THỊ HẰNG")).isEqualTo("dang thi hang");
        assertThat(VietnameseText.toSearchForm("Nguyên")).isEqualTo("nguyen");
        assertThat(VietnameseText.toSearchForm("Phạm Thị Ngọc Ánh")).isEqualTo("pham thi ngoc anh");
    }

    @Test
    @DisplayName("Precomposed and combining-mark spellings should give the same result")
    void unicodeFormsAreEquivalent() {
        String composed = "Nguyễn Văn Đạt";
        String decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD);

        assertThat(decomposed).isNotEqualTo(composed);
        assertThat(VietnameseText.toSearchForm(decomposed)).isEqualTo(VietnameseText.toSearchForm(composed));
    }

    @Test
    @DisplayName("Extra whitespace should be collapsed and trimmed")
    void collapsesWhitespace() {
        assertThat(VietnameseText.toSearchForm("  Lê   Văn \t Tám ")).isEqualTo("le van tam");
    }

    @Test
    @DisplayName("Plain ASCII should only be lower-cased, and null stays null")
    void asciiAndNull() {
        assertThat(VietnameseText.toSearchForm("David Miller")).isEqualTo("david miller");
        assertThat(VietnameseText.toSearchForm("")).isEmpty();
        assertThat(VietnameseText.toSearchForm(null)).isNull();
    }
}
