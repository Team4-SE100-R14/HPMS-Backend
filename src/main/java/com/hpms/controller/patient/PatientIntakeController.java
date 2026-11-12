package com.hpms.controller.patient;

import com.hpms.constant.PatientConstants;
import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.request.patient.SearchPatientRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.dto.response.patient.PatientRegisteredResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.service.patient.PatientRegistrationService;
import com.hpms.service.patient.PatientSearchService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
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
 * Front-desk patient intake: lookup (UC-ADM-01), the detail of one patient and registration (UC-ADM-02).
 * Receptionists only. Searching is a POST so the CCCD or phone number travels in the body and stays out of URLs and
 * access logs.
 */
@RestController
@RequestMapping("/api/v1/patients")
@PreAuthorize(PatientConstants.RECEPTIONIST_ONLY)
public class PatientIntakeController {

    private final PatientSearchService searchService;
    private final PatientRegistrationService registrationService;

    public PatientIntakeController(PatientSearchService searchService,
                                   PatientRegistrationService registrationService) {
        this.searchService = searchService;
        this.registrationService = registrationService;
    }

    @PostMapping("/search")
    public ResponseEntity<BaseResponse<List<PatientSummaryResponse>>> search(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SearchPatientRequest request) {
        List<PatientSummaryResponse> patients = searchService.search(request, jwt.getSubject());
        String message = patients.isEmpty() ? "Không tìm thấy bệnh nhân trùng khớp" : "Đã tìm thấy bệnh nhân";
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok(message, patients));
    }

    @GetMapping("/{patientId}")
    public ResponseEntity<BaseResponse<PatientDetailResponse>> detail(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String patientId) {
        PatientDetailResponse detail = searchService.getDetail(patientId, jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã tìm thấy bệnh nhân", detail));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<PatientRegisteredResponse>> register(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RegisterPatientRequest request) {
        PatientRegisteredResponse registered = registrationService.register(request, jwt.getSubject());
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.created("Đăng ký thành công", registered));
    }
}
