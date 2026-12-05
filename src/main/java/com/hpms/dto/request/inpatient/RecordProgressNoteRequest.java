package com.hpms.dto.request.inpatient;

import com.hpms.constant.InpatientConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * What a doctor charts on a round. The edges of every text are trimmed before the limits are checked, so a narrative
 * padded with spaces does not pass the minimum length, and an optional text that is only spaces is left out.
 *
 * @param clinicalNarrative    the course of the illness, 10 to 2000 characters
 * @param assessment           the clinical assessment, optional
 * @param examinationFindings  the findings of the examination, optional
 * @param treatmentAdjustments the changes made to the treatment, optional
 */
public record RecordProgressNoteRequest(
        @NotBlank(message = "Vui lòng nhập diễn biến bệnh (tối thiểu 10 ký tự)")
        @Size(min = InpatientConstants.NOTE_NARRATIVE_MIN_LENGTH, max = InpatientConstants.NOTE_TEXT_MAX_LENGTH,
                message = "Diễn biến bệnh phải từ 10 đến 2000 ký tự")
        String clinicalNarrative,
        @Size(max = InpatientConstants.NOTE_TEXT_MAX_LENGTH, message = "Nhận định lâm sàng tối đa 2000 ký tự")
        String assessment,
        @Size(max = InpatientConstants.NOTE_TEXT_MAX_LENGTH, message = "Kết quả thăm khám tối đa 2000 ký tự")
        String examinationFindings,
        @Size(max = InpatientConstants.NOTE_TEXT_MAX_LENGTH, message = "Điều chỉnh điều trị tối đa 2000 ký tự")
        String treatmentAdjustments
) {

    /** Trims the edges before validation; an optional text with nothing in it becomes empty. */
    public RecordProgressNoteRequest {
        clinicalNarrative = strip(clinicalNarrative);
        assessment = emptyIfBlank(assessment);
        examinationFindings = emptyIfBlank(examinationFindings);
        treatmentAdjustments = emptyIfBlank(treatmentAdjustments);
    }

    private static String strip(String text) {
        return text == null ? null : text.strip();
    }

    private static String emptyIfBlank(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
