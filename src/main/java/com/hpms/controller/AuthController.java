package com.hpms.controller;

import com.hpms.config.AuthProperties;
import com.hpms.dto.request.LoginRequest;
import com.hpms.dto.request.MfaCodeRequest;
import com.hpms.dto.request.RecoveryCodeRequest;
import com.hpms.dto.response.AuthTokenResponse;
import com.hpms.dto.response.BaseResponse;
import com.hpms.dto.response.LoginResponse;
import com.hpms.dto.response.MfaSetupResponse;
import com.hpms.service.AuthService;
import com.hpms.service.IssuedTokens;
import com.hpms.service.SessionService;
import com.hpms.util.AuthConstants;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Login (password step), multi-factor authentication and token refresh endpoints.
 * The {@code /mfa/**} endpoints accept only the short-lived {@code mfa_pending}
 * bearer token.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final SessionService sessionService;
    private final AuthProperties authProperties;

    public AuthController(AuthService authService, SessionService sessionService, AuthProperties authProperties) {
        this.authService = authService;
        this.sessionService = sessionService;
        this.authProperties = authProperties;
    }

    @PostMapping("/login")
    public ResponseEntity<BaseResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request) {
        LoginResponse response = authService.login(request);
        return noStore().body(BaseResponse.ok("Xác thực mật khẩu thành công", response));
    }

    @PostMapping("/mfa/setup")
    public ResponseEntity<BaseResponse<MfaSetupResponse>> beginMfaSetup(@AuthenticationPrincipal Jwt jwt) {
        MfaSetupResponse response = authService.beginMfaSetup(jwt.getSubject(), jwt.getId());
        return noStore().body(BaseResponse.ok("Đã khởi tạo thiết lập xác thực 2 bước", response));
    }

    @PostMapping("/mfa/setup/confirm")
    public ResponseEntity<BaseResponse<AuthTokenResponse>> confirmMfaSetup(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MfaCodeRequest request) {
        IssuedTokens tokens = authService.confirmMfaSetup(jwt.getSubject(), jwt.getId(), request.code());
        return tokenResponse(tokens);
    }

    @PostMapping("/mfa/verify")
    public ResponseEntity<BaseResponse<AuthTokenResponse>> verifyMfa(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody MfaCodeRequest request) {
        IssuedTokens tokens = authService.verifyMfa(jwt.getSubject(), jwt.getId(), request.code());
        return tokenResponse(tokens);
    }

    @PostMapping("/mfa/recovery-verify")
    public ResponseEntity<BaseResponse<AuthTokenResponse>> verifyRecoveryCode(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RecoveryCodeRequest request) {
        IssuedTokens tokens = authService.verifyRecoveryCode(jwt.getSubject(), jwt.getId(), request.recoveryCode());
        return tokenResponse(tokens);
    }

    /**
     * Public route: the access token has usually expired by now, so the caller proves itself with
     * the HttpOnly refresh cookie alone.
     */
    @PostMapping("/refresh")
    public ResponseEntity<BaseResponse<AuthTokenResponse>> refresh(
            @CookieValue(name = AuthConstants.REFRESH_COOKIE_NAME, required = false) String refreshToken) {
        return tokenResponse(sessionService.refresh(refreshToken), "Làm mới phiên đăng nhập thành công");
    }

    private ResponseEntity<BaseResponse<AuthTokenResponse>> tokenResponse(IssuedTokens tokens) {
        return tokenResponse(tokens, "Đăng nhập thành công");
    }

    private ResponseEntity<BaseResponse<AuthTokenResponse>> tokenResponse(IssuedTokens tokens, String message) {
        ResponseCookie refreshCookie = ResponseCookie.from(AuthConstants.REFRESH_COOKIE_NAME, tokens.refreshToken())
                .httpOnly(true)
                .secure(authProperties.cookieSecure())
                .sameSite("Strict")
                .path(AuthConstants.REFRESH_COOKIE_PATH)
                .maxAge(tokens.refreshTtl())
                .build();
        return noStore()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(BaseResponse.ok(message, tokens.body()));
    }

    private static ResponseEntity.BodyBuilder noStore() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore());
    }
}
