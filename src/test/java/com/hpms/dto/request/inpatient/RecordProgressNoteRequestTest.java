package com.hpms.dto.request.inpatient;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RecordProgressNoteRequestTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<ConstraintViolation<RecordProgressNoteRequest>> check(String narrative, String assessment,
                                                                      String findings, String adjustments) {
        return validator.validate(new RecordProgressNoteRequest(narrative, assessment, findings, adjustments));
    }

    @Test
    @DisplayName("A narrative of 10 to 2000 characters is valid with or without the optional texts")
    void acceptsAValidRequest() {
        assertThat(check("x".repeat(10), null, null, null)).isEmpty();
        assertThat(check("x".repeat(2000), "Ổn định", "Phổi sạch", "Giữ phác đồ")).isEmpty();
    }

    @Test
    @DisplayName("The narrative is counted after its edges are trimmed: padding does not make it long enough")
    void narrativeIsCountedWithoutPadding() {
        assertThat(check("  " + "x".repeat(9) + "  ", null, null, null)).isNotEmpty();
        assertThat(check("  " + "x".repeat(10) + "  ", null, null, null)).isEmpty();
    }

    @Test
    @DisplayName("A narrative of 9 or of 2001 characters is refused, and so is one that is empty or only spaces")
    void narrativeOutOfBounds() {
        assertThat(check("x".repeat(9), null, null, null)).isNotEmpty();
        assertThat(check("x".repeat(2001), null, null, null)).isNotEmpty();
        for (String empty : new String[]{null, "", "          "}) {
            assertThat(check(empty, null, null, null)).isNotEmpty();
        }
    }

    @Test
    @DisplayName("Each optional text may hold 2000 characters and not one more")
    void optionalTextLimits() {
        assertThat(check("x".repeat(10), "a".repeat(2000), "b".repeat(2000), "c".repeat(2000))).isEmpty();
        assertThat(check("x".repeat(10), "a".repeat(2001), null, null)).hasSize(1);
        assertThat(check("x".repeat(10), null, "b".repeat(2001), null)).hasSize(1);
        assertThat(check("x".repeat(10), null, null, "c".repeat(2001))).hasSize(1);
    }

    @Test
    @DisplayName("An optional text of only spaces is left out, and the others lose their padding")
    void optionalTextsAreCleaned() {
        RecordProgressNoteRequest request = new RecordProgressNoteRequest(
                "  Bệnh nhân ổn định  ", "     ", "", "  Giữ phác đồ  ");

        assertThat(request.clinicalNarrative()).isEqualTo("Bệnh nhân ổn định");
        assertThat(request.assessment()).isNull();
        assertThat(request.examinationFindings()).isNull();
        assertThat(request.treatmentAdjustments()).isEqualTo("Giữ phác đồ");
    }
}
