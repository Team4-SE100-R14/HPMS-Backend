package com.hpms.controller.patient;

import com.hpms.constant.PatientConstants;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.service.patient.PatientPortalService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The patient portal: a patient reads their own record, read-only. The patient is the one the access token belongs
 * to; {@code patientId} is optional and, when given, must be that same patient, otherwise the request is refused.
 * Responses hold personal data, so none of them is cacheable.
 */
@RestController
@RequestMapping("/api/v1/patient")
@PreAuthorize(PatientConstants.PATIENT_ONLY)
public class PatientPortalController {

    private final PatientPortalService portalService;

    public PatientPortalController(PatientPortalService portalService) {
        this.portalService = portalService;
    }

    @GetMapping("/profile")
    public ResponseEntity<BaseResponse<PatientProfileResponse>> profile(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId) {
        PatientProfileResponse profile = portalService.profile(jwt.getSubject(), patientId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Hồ sơ sức khỏe của tôi", profile));
    }
}
