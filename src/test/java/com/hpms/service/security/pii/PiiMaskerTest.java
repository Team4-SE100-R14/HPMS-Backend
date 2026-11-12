package com.hpms.service.security.pii;

import com.hpms.enums.PiiField;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PiiMaskerTest {

    @Test
    @DisplayName("Should keep the first and last 3 digits of a CCCD and a phone number")
    void masksWellFormedValues() {
        assertThat(PiiMasker.mask(PiiField.CITIZEN_ID, "079095000123")).isEqualTo("079xxxxxx123");
        assertThat(PiiMasker.mask(PiiField.PHONE_NUMBER, "0901234567")).isEqualTo("090xxxx567");
        assertThat(PiiMasker.mask(PiiField.EMERGENCY_CONTACT_PHONE, "0907000007")).isEqualTo("090xxxx007");
    }

    @Test
    @DisplayName("Should show optional empty values as empty rather than as a placeholder")
    void keepsEmptyValuesEmpty() {
        assertThat(PiiMasker.mask(PiiField.CITIZEN_ID, null)).isNull();
        assertThat(PiiMasker.mask(PiiField.CITIZEN_ID, "")).isEmpty();
        assertThat(PiiMasker.mask(PiiField.CITIZEN_ID, "   ")).isEmpty();
    }

    @Test
    @DisplayName("Should hide a malformed value completely and never exceed the masked column width")
    void hidesMalformedValuesEntirely() {
        assertThat(PiiMasker.mask(PiiField.CITIZEN_ID, "0790950001")).isEqualTo("xxxxxxxxxx");
        assertThat(PiiMasker.mask(PiiField.PHONE_NUMBER, "09012345ab")).isEqualTo("xxxxxxxxxx");
        assertThat(PiiMasker.mask(PiiField.PHONE_NUMBER, "9".repeat(60))).hasSize(20).matches("x+");
    }

    @Test
    @DisplayName("Should refuse to mask a field that is not shown masked")
    void refusesNonMaskedFields() {
        assertThatThrownBy(() -> PiiMasker.mask(PiiField.HEALTH_INSURANCE_NUMBER, "DN479095000005"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Should report whether a value has the expected shape")
    void detectsWellFormedValues() {
        assertThat(PiiMasker.isWellFormed(PiiField.CITIZEN_ID, "079095000123")).isTrue();
        assertThat(PiiMasker.isWellFormed(PiiField.CITIZEN_ID, "07909500012")).isFalse();
        assertThat(PiiMasker.isWellFormed(PiiField.CITIZEN_ID, "07909500012a")).isFalse();
        assertThat(PiiMasker.isWellFormed(PiiField.CITIZEN_ID, null)).isFalse();
    }
}
