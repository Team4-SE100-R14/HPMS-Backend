package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.constant.ClinicalConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.dto.request.inpatient.AdmitPatientRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.inpatient.AdmissionResponse;
import com.hpms.service.inpatient.InpatientAdmissionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admits a patient as an inpatient from the visit being examined. Doctors only; that the doctor is the one examining
 * the visit is verified by the service.
 */
@RestController
@RequestMapping("/api/v1/encounters")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class InpatientAdmissionController {

    private final InpatientAdmissionService admissionService;

    public InpatientAdmissionController(InpatientAdmissionService admissionService) {
        this.admissionService = admissionService;
    }

    /**
     * Signs the visit off and creates the inpatient record, which waits for a bed. The {@code Idempotency-Key} header
     * is optional in the signature only so that a missing one is answered by the service with the documented error
     * ({@code CLI_011}), like a malformed one. The same request sent again gets the first record back with 200 and
     * {@code Idempotent-Replayed: true}.
     */
    @PostMapping("/{encounterId}/admission")
    public ResponseEntity<BaseResponse<AdmissionResponse>> admitPatient(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @RequestHeader(name = ClinicalConstants.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody AdmitPatientRequest request) {
        Idempotent<AdmissionResponse> admission =
                admissionService.admit(encounterId, request, idempotencyKey, jwt.getSubject());
        return IdempotentResponses.of(admission.replayed(), HttpStatus.CREATED).body(admission.replayed()
                ? BaseResponse.ok("Chỉ định nhập viện đã được ghi nhận trước đó", admission.body())
                : BaseResponse.created("Đã chỉ định nhập viện, bệnh nhân chờ xếp giường", admission.body()));
    }
}
