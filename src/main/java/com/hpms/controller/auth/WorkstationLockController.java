package com.hpms.controller.auth;

import com.hpms.config.AuthProperties;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.request.auth.WorkstationUnlockRequest;
import com.hpms.dto.response.auth.AuthTokenResponse;
import com.hpms.dto.response.auth.WorkstationLockStatusResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.auth.WorkstationLockService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints for locking and unlocking a staff workstation screen without losing form state (UC-AUTH-04).
 */
@RestController
@RequestMapping("/api/v1/auth/workstation")
public class WorkstationLockController {

    private final WorkstationLockService workstationLockService;
    private final AuthProperties authProperties;

    /** Creates the workstation lock controller with service and cookie configuration. */
    public WorkstationLockController(WorkstationLockService workstationLockService, AuthProperties authProperties) {
        this.workstationLockService = workstationLockService;
        this.authProperties = authProperties;
    }

    /** Temporarily locks the caller's active workstation session while preserving the session record. */
    @PostMapping("/lock")
    public ResponseEntity<BaseResponse<WorkstationLockStatusResponse>> lock(@AuthenticationPrincipal Jwt jwt) {
        WorkstationLockStatusResponse status = workstationLockService.lock(
                jwt.getSubject(),
                jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID),
                jwt.getClaimAsString(AuthConstants.CLAIM_ROLE));
        return AuthCookies.noStore().body(BaseResponse.ok("Đã khóa màn hình máy trạm", status));
    }

    /** Reports whether the caller's current session is locked and how many unlock attempts remain. */
    @GetMapping("/status")
    public ResponseEntity<BaseResponse<WorkstationLockStatusResponse>> status(
            @AuthenticationPrincipal Jwt jwt,
            @CookieValue(name = AuthConstants.REFRESH_COOKIE_NAME, required = false) String refreshToken) {
        WorkstationLockStatusResponse status = workstationLockService.status(
                jwt == null ? null : jwt.getSubject(),
                jwt == null ? null : jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID),
                refreshToken);
        return AuthCookies.noStore().body(BaseResponse.ok("Trạng thái khóa máy trạm", status));
    }

    /**
     * Verifies the account password to unlock the workstation, rotating tokens on success or clearing
     * the refresh cookie when 5 consecutive attempts fail.
     */
    @PostMapping("/unlock")
    public ResponseEntity<BaseResponse<AuthTokenResponse>> unlock(
            @AuthenticationPrincipal Jwt jwt,
            @CookieValue(name = AuthConstants.REFRESH_COOKIE_NAME, required = false) String refreshToken,
            @Valid @RequestBody WorkstationUnlockRequest request) {
        try {
            IssuedTokens tokens = workstationLockService.unlock(
                    jwt == null ? null : jwt.getSubject(),
                    jwt == null ? null : jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID),
                    refreshToken,
                    request.password());
            return AuthCookies.tokenResponse(authProperties, tokens, "Mở khóa màn hình máy trạm thành công");
        } catch (AppException ex) {
            if (AuthErrorCode.WORKSTATION_UNLOCK_ATTEMPTS_EXCEEDED.code().equals(ex.getCode())) {
                ResponseCookie expiredCookie = AuthCookies.expiredRefreshCookie(authProperties);
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .cacheControl(CacheControl.noStore())
                        .header(HttpHeaders.SET_COOKIE, expiredCookie.toString())
                        .body(BaseResponse.error(ex.getStatus(), ex.getMessage(), ex.getCode()));
            }
            throw ex;
        }
    }
}
