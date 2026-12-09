package com.hpms.controller.auth;

import com.hpms.dto.request.auth.RegenerateRecoveryCodesRequest;
import com.hpms.dto.response.auth.RecoveryCodeStatusResponse;
import com.hpms.dto.response.auth.RecoveryCodesResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.auth.MfaRecoveryCodeService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Self-service management of the caller's MFA recovery codes. Unlike the rest of {@code /mfa/**}, which belongs
 * to the login in progress, this needs a fully authenticated access token (see {@code SecurityConfig}).
 */
@RestController
@RequestMapping("/api/v1/auth/mfa/recovery-codes")
public class MfaRecoveryCodeController {

    private final MfaRecoveryCodeService recoveryCodeService;

    public MfaRecoveryCodeController(MfaRecoveryCodeService recoveryCodeService) {
        this.recoveryCodeService = recoveryCodeService;
    }

    /** How many recovery codes the caller can still use, out of one full set. */
    @GetMapping("/status")
    public ResponseEntity<BaseResponse<RecoveryCodeStatusResponse>> status(@AuthenticationPrincipal Jwt jwt) {
        RecoveryCodeStatusResponse response = recoveryCodeService.status(jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(BaseResponse.ok("Số mã khôi phục còn hiệu lực", response));
    }

    /** Replaces all recovery codes. The new ones are in the response and nowhere else. */
    @PostMapping("/regenerate")
    public ResponseEntity<BaseResponse<RecoveryCodesResponse>> regenerate(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RegenerateRecoveryCodesRequest request) {
        RecoveryCodesResponse response = recoveryCodeService.regenerate(
                jwt.getSubject(), request.currentPassword(), request.code(), request.recoveryCode());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(BaseResponse.ok("Đã tạo lại mã khôi phục. Các mã cũ không còn hiệu lực", response));
    }
}
