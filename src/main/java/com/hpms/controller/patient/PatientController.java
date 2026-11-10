package com.hpms.controller;

import com.hpms.dto.request.UnmaskRequest;
import com.hpms.dto.response.BaseResponse;
import com.hpms.dto.response.UnmaskResponse;
import com.hpms.service.PatientPiiService;
import com.hpms.util.AuthConstants;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Patient identity data endpoints for hospital staff. (The patient portal lives under
 * {@code /api/v1/patient/**} and is a separate surface.)
 */
@RestController
@RequestMapping("/api/v1/patients")
public class PatientController {

    private final PatientPiiService patientPiiService;

    public PatientController(PatientPiiService patientPiiService) {
        this.patientPiiService = patientPiiService;
    }

    /**
     * Reveals one masked attribute of one patient. Every call, allowed or refused, is audited, and the
     * plaintext is never cacheable.
     */
    @PostMapping("/{patientId}/unmask")
    public ResponseEntity<BaseResponse<UnmaskResponse>> unmask(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String patientId,
            @Valid @RequestBody UnmaskRequest request) {
        UnmaskResponse response = patientPiiService.unmask(
                jwt.getSubject(), jwt.getClaimAsString(AuthConstants.CLAIM_ROLE), patientId, request.attribute());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã giải mã thông tin", response));
    }
}
