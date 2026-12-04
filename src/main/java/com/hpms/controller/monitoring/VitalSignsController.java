package com.hpms.controller.monitoring;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.monitoring.RecordVitalsRequest;
import com.hpms.dto.request.monitoring.VoidVitalsRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.monitoring.AdmittedPatientResponse;
import com.hpms.dto.response.monitoring.InpatientVitalsContextResponse;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.monitoring.VitalSignsService;
import com.hpms.service.monitoring.VitalSignsVoidService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Bedside vital sign charting (UC-REC-05.1.a to 05.1.c), reading the history of a patient and voiding a wrong sheet.
 * Nurses and doctors only, and only for patients of the wards in their token ({@code khoaPhongIds}). Responses carry
 * clinical data, so none is cached. Saving answers 201 at once; the evaluation of the sheet never blocks it.
 *
 * <p><b>Measuring again after a void.</b> Voiding and measuring again are two calls. Between them the patient has no
 * newer valid sheet, and a repeated {@code POST /vitals} after a network error would store the sheet twice. The new
 * sheet must carry the time of the new measurement: if it is given the time of the voided one, and a valid sheet
 * measured later exists, it counts as a back-fill and raises no alert even when it is Red.
 */
@RestController
@RequestMapping("/api/v1/monitoring")
@PreAuthorize(MonitoringConstants.BEDSIDE_STAFF)
public class VitalSignsController {

    private final VitalSignsService vitalSignsService;
    private final VitalSignsVoidService voidService;

    public VitalSignsController(VitalSignsService vitalSignsService, VitalSignsVoidService voidService) {
        this.vitalSignsService = vitalSignsService;
        this.voidService = voidService;
    }

    /** The patients under treatment in the wards of the caller. */
    @GetMapping("/inpatients")
    public ResponseEntity<BaseResponse<List<AdmittedPatientResponse>>> admittedPatients(
            @AuthenticationPrincipal Jwt jwt) {
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok(vitalSignsService.admittedPatients(wardsOf(jwt))));
    }

    @GetMapping("/inpatients/{inpatientId}/vitals-context")
    public ResponseEntity<BaseResponse<InpatientVitalsContextResponse>> context(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String inpatientId) {
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok(vitalSignsService.context(inpatientId, wardsOf(jwt))));
    }

    /** The sheets of a patient, newest first; voided ones only with {@code includeVoided=true}. */
    @GetMapping("/inpatients/{inpatientId}/vitals")
    public ResponseEntity<BaseResponse<List<VitalSignsResponse>>> history(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String inpatientId,
            @RequestParam(defaultValue = "false") boolean includeVoided,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + MonitoringConstants.DEFAULT_HISTORY_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > MonitoringConstants.MAX_HISTORY_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Trang phải từ 0 và kích thước trang từ 1 đến "
                    + MonitoringConstants.MAX_HISTORY_PAGE_SIZE);
        }
        Page<VitalSignsResponse> result = vitalSignsService.history(inpatientId, includeVoided,
                PageRequest.of(page, size), wardsOf(jwt));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.okPaged(result.getContent(), meta));
    }

    @PostMapping("/vitals")
    public ResponseEntity<BaseResponse<VitalSignsResponse>> record(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RecordVitalsRequest request) {
        VitalSignsResponse saved = vitalSignsService.record(request, jwt.getSubject(), wardsOf(jwt));
        return NoStoreResponses.of(ResponseEntity.status(HttpStatus.CREATED))
                .body(BaseResponse.created("Đã lưu phiếu sinh hiệu", saved));
    }

    /** Voids a wrongly charted sheet; the reason is kept with the sheet and in the audit log. */
    @PostMapping("/vitals/{vitalsId}/void")
    public ResponseEntity<BaseResponse<VitalSignsResponse>> voidSheet(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String vitalsId,
            @Valid @RequestBody VoidVitalsRequest request) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đã hủy phiếu sinh hiệu",
                voidService.voidSheet(vitalsId, request, jwt.getSubject(), wardsOf(jwt))));
    }

    private static List<String> wardsOf(Jwt jwt) {
        List<String> wards = jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS);
        return wards == null ? List.of() : wards;
    }
}
