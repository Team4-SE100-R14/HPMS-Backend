package com.hpms.service.patient;

import com.hpms.dto.request.patient.SearchPatientRequest;
import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;

import java.util.List;

/**
 * Patient lookup at the front desk (UC-ADM-01).
 */
public interface PatientSearchService {

    /**
     * Finds patients by exactly one criterion (citizen ID, phone number, or name with date of birth).
     * Every lookup is audited by criterion, never by the value searched for.
     *
     * @return at most {@code PatientConstants.MAX_SEARCH_RESULTS} patients with masked identity values;
     *         empty when nobody matches
     */
    List<PatientSummaryResponse> search(SearchPatientRequest request, String actorUserId);

    /**
     * One patient with display-masked identity values, served from the cache when it holds a copy and read from the
     * database otherwise (cache-aside). The cache never skips the audit: every call, hit or miss, is recorded.
     *
     * @throws com.hpms.exception.AppException {@code PAT_001} when the code is unknown (not cached, audited as a
     *                                         refusal)
     */
    PatientDetailResponse getDetail(String patientId, String actorUserId);
}
