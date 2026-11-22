package com.hpms.controller.encounter;

import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.encounter.AddendumResponse;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.service.encounter.AddendumOutcome;
import com.hpms.service.encounter.EncounterAddendumService;
import com.hpms.service.encounter.EncounterSignOffService;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Closing an outpatient encounter: sign-off and lock (UC-EXAM-03) and addenda on a locked encounter (UC-EXAM-04).
 * Doctors only; who may act on which encounter is decided by the service. Responses carry clinical data, so none
 * is cached.
 */
@RestController
@RequestMapping("/api/v1/encounters")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class EncounterController {

    private final EncounterSignOffService signOffService;
    private final EncounterAddendumService addendumService;

    public EncounterController(EncounterSignOffService signOffService, EncounterAddendumService addendumService) {
        this.signOffService = signOffService;
        this.addendumService = addendumService;
    }

    @PostMapping("/{encounterId}/sign-off")
    public ResponseEntity<BaseResponse<SignedEncounterResponse>> signOff(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @Valid @RequestBody SignOffRequest request) {
        SignedEncounterResponse signed = signOffService.signOff(encounterId, request, jwt.getSubject());
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Đã ký duyệt và khóa phiếu khám", signed));
    }

    /**
     * The {@code Idempotency-Key} header is optional in the signature only so that a missing one is answered by the
     * service with the documented error ({@code CLI_011}) like a malformed one. A retry with the same key gets the
     * first addendum back with 200 and {@code Idempotent-Replayed: true}.
     */
    @PostMapping("/{encounterId}/addenda")
    public ResponseEntity<BaseResponse<AddendumResponse>> addAddendum(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @RequestHeader(name = ClinicalConstants.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody AddendumRequest request) {
        AddendumOutcome outcome = addendumService.add(encounterId, request, idempotencyKey, jwt.getSubject());
        if (outcome.replayed()) {
            return noStore(ResponseEntity.ok()).header(ClinicalConstants.REPLAYED_HEADER, "true")
                    .body(BaseResponse.ok("Phụ lục đã được ghi nhận trước đó", outcome.addendum()));
        }
        return noStore(ResponseEntity.status(201))
                .body(BaseResponse.created("Đã thêm phụ lục bệnh án", outcome.addendum()));
    }

    @GetMapping("/{encounterId}/addenda")
    public ResponseEntity<BaseResponse<List<AddendumResponse>>> listAddenda(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId) {
        List<AddendumResponse> addenda = addendumService.list(encounterId, jwt.getSubject());
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Danh sách phụ lục bệnh án", addenda));
    }

    private static ResponseEntity.BodyBuilder noStore(ResponseEntity.BodyBuilder builder) {
        return builder.cacheControl(CacheControl.noStore()).header(HttpHeaders.PRAGMA, "no-cache");
    }
}
