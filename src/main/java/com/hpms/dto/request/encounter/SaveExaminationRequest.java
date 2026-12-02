package com.hpms.dto.request.encounter;

import jakarta.validation.constraints.Size;

/**
 * What a doctor saves of an examination while the visit is in progress (UC-EXAM-02): the same request serves the
 * automatic draft save and the manual one, and may be sent again with the same content any number of times.
 *
 * <p>Every field is optional, at least one must be sent. A field that is not sent is left as it is; a field that is
 * sent replaces what was saved. For the symptoms and the two codes an empty text clears the field. The reason for
 * the visit can be replaced but not emptied.
 *
 * <p>A diagnosis is given only as a code of the ICD-10 catalog; its name is taken from the catalog, never from the
 * request, so a diagnosis typed as free text cannot be saved. The length rules (reason 3 to 255, symptoms 5 to 2000
 * characters once the edges are trimmed) are checked by the service, which answers with {@code SYS_006}; the limits
 * here only keep an oversized request out.
 *
 * @param chiefComplaint       reason for the visit (LyDoKham)
 * @param clinicalSymptoms     clinical symptoms (TrieuChungLamSang)
 * @param preliminaryIcd10Code code of the preliminary diagnosis, chosen before the paraclinical results
 * @param finalIcd10Code       code of the final diagnosis, the one the sign-off needs
 */
public record SaveExaminationRequest(
        @Size(max = 1000, message = "Lý do khám quá dài")
        String chiefComplaint,
        @Size(max = 10000, message = "Triệu chứng lâm sàng quá dài")
        String clinicalSymptoms,
        @Size(max = 20, message = "Mã chẩn đoán sơ bộ không hợp lệ")
        String preliminaryIcd10Code,
        @Size(max = 20, message = "Mã chẩn đoán xác định không hợp lệ")
        String finalIcd10Code
) {
}
