package com.hpms.service.prescription;

import com.hpms.dto.request.prescription.SafetyCheckRequest;
import com.hpms.dto.response.prescription.SafetyCheckResponse;
import com.hpms.service.encounter.Caller;

/**
 * Service orchestrating clinical medication safety checks (UC-PRES-04.3, 04.4, 04.5):
 * <ul>
 *   <li>Allergy cross-check against patient medical history.</li>
 *   <li>Drug-drug interaction check (local database cache + external RxCheck).</li>
 *   <li>System decision calculation (ALLOW, WARNING, BLOCK) and clinical justification handling.</li>
 * </ul>
 */
public interface PrescriptionSafetyService {

    /**
     * Evaluates the safety of an electronic prescription draft and records an append-only snapshot.
     *
     * @param caller         the authenticated examining doctor
     * @param prescriptionId the prescription identifier ({@code DT-YY-xxxx})
     * @param request        optional clinical justification if overriding previous warnings
     * @return structured safety evaluation result
     */
    SafetyCheckResponse evaluate(Caller caller, String prescriptionId, SafetyCheckRequest request);

    /**
     * Reads the latest safety check snapshot of a prescription.
     *
     * @param caller         the authenticated user
     * @param prescriptionId the prescription identifier
     * @return latest safety check snapshot
     */
    SafetyCheckResponse getLatest(Caller caller, String prescriptionId);
}
