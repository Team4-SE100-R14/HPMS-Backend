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
import com.hpms.util.AuthConstants;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Login (password step) and multi-factor authentication endpoints.
 * The {@code /mfa/**} endpoints accept only the short-lived {@code mfa_pending}
 * bearer token.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthProperties authProperties;

    public AuthController(AuthService authService, AuthProperties authProperties) {
        this.authService = authService;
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

    private ResponseEntity<BaseResponse<AuthTokenResponse>> tokenResponse(IssuedTokens tokens) {
        ResponseCookie refreshCookie = ResponseCookie.from(AuthConstants.REFRESH_COOKIE_NAME, tokens.refreshToken())
                .httpOnly(true)
                .secure(authProperties.cookieSecure())
                .sameSite("Strict")
                .path(AuthConstants.REFRESH_COOKIE_PATH)
                .maxAge(tokens.refreshTtl())
                .build();
        return noStore()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(BaseResponse.ok("Đăng nhập thành công", tokens.body()));
    }

    private static ResponseEntity.BodyBuilder noStore() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore());
    }
}
