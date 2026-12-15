package com.hpms.controller.auth;

import com.hpms.config.AuthProperties;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.request.auth.ChangePasswordRequest;
import com.hpms.dto.request.auth.LoginRequest;
import com.hpms.dto.request.auth.LogoutRequest;
import com.hpms.dto.request.auth.MfaCodeRequest;
import com.hpms.dto.request.auth.RecoveryCodeRequest;
import com.hpms.dto.response.auth.AuthTokenResponse;
import com.hpms.dto.response.auth.LoginResponse;
import com.hpms.enums.LoginAudience;
import com.hpms.dto.response.auth.MfaSetupResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.auth.AuthService;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.auth.PasswordService;
import com.hpms.service.auth.SessionService;
import jakarta.validation.Valid;
import java.time.Duration;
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
    private final PasswordService passwordService;
    private final AuthProperties authProperties;

    public AuthController(AuthService authService, SessionService sessionService, PasswordService passwordService,
                          AuthProperties authProperties) {
        this.authService = authService;
        this.sessionService = sessionService;
        this.passwordService = passwordService;
        this.authProperties = authProperties;
    }

    /** Login of the staff of the hospital; a patient's account is refused here as a wrong password is. */
    @PostMapping("/staff/login")
    public ResponseEntity<BaseResponse<LoginResponse>> staffLogin(@Valid @RequestBody LoginRequest request) {
        return login(LoginAudience.STAFF, request);
    }

    /** Login of the patients of the web portal; a staff account is refused here as a wrong password is. */
    @PostMapping("/patient/login")
    public ResponseEntity<BaseResponse<LoginResponse>> patientLogin(@Valid @RequestBody LoginRequest request) {
        return login(LoginAudience.PATIENT, request);
    }

    private ResponseEntity<BaseResponse<LoginResponse>> login(LoginAudience audience, LoginRequest request) {
        LoginResponse response = authService.login(audience, request);
        return AuthCookies.noStore().body(BaseResponse.ok("Xác thực mật khẩu thành công", response));
    }

    @PostMapping("/mfa/setup")
    public ResponseEntity<BaseResponse<MfaSetupResponse>> beginMfaSetup(@AuthenticationPrincipal Jwt jwt) {
        MfaSetupResponse response = authService.beginMfaSetup(jwt.getSubject(), jwt.getId());
        return AuthCookies.noStore().body(BaseResponse.ok("Đã khởi tạo thiết lập xác thực 2 bước", response));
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

    /**
     * Ends the caller's session, or every session of the user with {@code {"allDevices": true}}.
     * The caller is known by the access token, or by the refresh cookie when no token is sent, so a workstation
     * locked for longer than the token lives can still be logged out. A revoked or expired one gets 401.
     */
    @PostMapping("/logout")
    public ResponseEntity<BaseResponse<Void>> logout(
            @AuthenticationPrincipal Jwt jwt,
            @CookieValue(name = AuthConstants.REFRESH_COOKIE_NAME, required = false) String refreshToken,
            @RequestBody(required = false) LogoutRequest request) {
        boolean allDevices = request != null && request.endAllDevices();
        if (jwt != null) {
            sessionService.logout(jwt.getSubject(), jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID), allDevices);
        } else {
            sessionService.logoutByRefreshToken(refreshToken, allDevices);
        }

        ResponseCookie expiredCookie = AuthCookies.expiredRefreshCookie(authProperties);
        return AuthCookies.noStore()
                .header(HttpHeaders.SET_COOKIE, expiredCookie.toString())
                .body(BaseResponse.ok(allDevices
                        ? "Đã đăng xuất khỏi tất cả thiết bị"
                        : "Đăng xuất thành công"));
    }

    /**
     * Replaces the caller's password. Also the only thing, besides logging out, that a user holding a
     * temporary password is allowed to do. Every session ends, so the user signs in again with the new
     * password.
     */
    @PostMapping("/change-password")
    public ResponseEntity<BaseResponse<Void>> changePassword(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChangePasswordRequest request) {
        passwordService.changePassword(jwt.getSubject(), request.currentPassword(), request.newPassword());

        ResponseCookie expiredCookie = AuthCookies.expiredRefreshCookie(authProperties);
        return AuthCookies.noStore()
                .header(HttpHeaders.SET_COOKIE, expiredCookie.toString())
                .body(BaseResponse.ok("Đổi mật khẩu thành công. Vui lòng đăng nhập lại bằng mật khẩu mới"));
    }

    private ResponseEntity<BaseResponse<AuthTokenResponse>> tokenResponse(IssuedTokens tokens) {
        return AuthCookies.tokenResponse(authProperties, tokens, "Đăng nhập thành công");
    }

    private ResponseEntity<BaseResponse<AuthTokenResponse>> tokenResponse(IssuedTokens tokens, String message) {
        return AuthCookies.tokenResponse(authProperties, tokens, message);
    }
}
