package com.hpms.controller.monitoring;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.request.monitoring.RecordVitalsRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.monitoring.AdmittedPatientResponse;
import com.hpms.dto.response.monitoring.InpatientVitalsContextResponse;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.service.monitoring.VitalSignsService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Bedside vital sign charting (UC-REC-05.1.a to 05.1.c). Nurses and doctors only. Responses carry clinical data, so
 * none is cached. Saving answers 201 at once; the evaluation of the sheet never blocks it.
 */
@RestController
@RequestMapping("/api/v1/monitoring")
@PreAuthorize(MonitoringConstants.BEDSIDE_STAFF)
public class VitalSignsController {

    private final VitalSignsService vitalSignsService;

    public VitalSignsController(VitalSignsService vitalSignsService) {
        this.vitalSignsService = vitalSignsService;
    }

    /** The patients under treatment in the wards of the caller (claim {@code khoaPhongIds}). */
    @GetMapping("/inpatients")
    public ResponseEntity<BaseResponse<List<AdmittedPatientResponse>>> admittedPatients(
            @AuthenticationPrincipal Jwt jwt) {
        List<String> wards = jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS);
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok(vitalSignsService.admittedPatients(wards)));
    }

    @GetMapping("/inpatients/{inpatientId}/vitals-context")
    public ResponseEntity<BaseResponse<InpatientVitalsContextResponse>> context(@PathVariable String inpatientId) {
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok(vitalSignsService.context(inpatientId)));
    }

    @PostMapping("/vitals")
    public ResponseEntity<BaseResponse<VitalSignsResponse>> record(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RecordVitalsRequest request) {
        VitalSignsResponse saved = vitalSignsService.record(request, jwt.getSubject());
        return noStore(ResponseEntity.status(HttpStatus.CREATED))
                .body(BaseResponse.created("Đã lưu phiếu sinh hiệu", saved));
    }

    private static ResponseEntity.BodyBuilder noStore(ResponseEntity.BodyBuilder builder) {
        return builder.header(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
    }
}
