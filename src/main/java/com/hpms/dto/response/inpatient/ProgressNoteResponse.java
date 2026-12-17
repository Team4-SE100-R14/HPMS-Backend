package com.hpms.dto.response.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;

import java.time.Instant;

/**
 * A progress note of an inpatient record, as it was charted.
 *
 * @param noteId               the code of the note
 * @param inpatientId          the record the note belongs to
 * @param recordedAt           when the note was charted, set by the server
 * @param doctor               the doctor who charted it
 * @param clinicalNarrative    the course of the illness
 * @param assessment           the clinical assessment; {@code null} when none was charted
 * @param examinationFindings  the findings of the examination; {@code null} when none was charted
 * @param treatmentAdjustments the changes made to the treatment; {@code null} when none was charted
 */
public record ProgressNoteResponse(
        String noteId,
        String inpatientId,
        Instant recordedAt,
        DoctorSummary doctor,
        String clinicalNarrative,
        String assessment,
        String examinationFindings,
        String treatmentAdjustments
) {
}
