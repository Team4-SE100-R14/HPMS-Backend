package com.hpms.service.patient;

import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultDetailResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The paraclinical results (laboratory tests and imaging) a patient sees of their own record through the portal.
 * Read-only: nothing here changes a record. A result is shown only once its service line is completed and the doctor
 * has confirmed having read the results of the order it belongs to.
 */
public interface PatientParaclinicalPortalService {

    /**
     * The results of the patient the logged-in account belongs to, the most recently completed first. One line is
     * one service line, with the order it belongs to.
     *
     * @param userId             the authenticated account (JWT {@code sub})
     * @param requestedPatientId the patient the client asked for, or {@code null} for the account's own
     * @throws com.hpms.exception.AppException {@code PAT_013} (403) when another patient is asked for,
     *         {@code PAT_014} (404) when the account is not linked to a patient
     */
    Page<PatientParaclinicalResultSummaryResponse> listPublishedResults(String userId, String requestedPatientId,
            Pageable pageable);

    /**
     * One result with its conclusion and the description of its files.
     *
     * @throws com.hpms.exception.AppException {@code PAT_016} (404) when the result does not exist, is not published
     *         or is not the patient's (one answer for all three, so a patient cannot probe for other results);
     *         {@code PAT_013} and {@code PAT_014} as for {@link #listPublishedResults}
     */
    PatientParaclinicalResultDetailResponse getPublishedResult(String userId, String requestedPatientId,
            String detailId);

    /**
     * A short-lived signed URL to view or download one file of a result. The access is recorded before the URL is
     * handed out.
     *
     * @throws com.hpms.exception.AppException {@code PAT_016} (404) when the result or the file is not one the patient
     *         may see, or the file is not a file of that result; {@code PAT_013} and {@code PAT_014} as for
     *         {@link #listPublishedResults}
     */
    AttachmentDownloadResponse downloadUrl(String userId, String requestedPatientId, String detailId,
                                           String attachmentId);
}
