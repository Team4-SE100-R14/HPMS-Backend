package com.hpms.controller.auth;

import com.hpms.config.AuthProperties;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.response.auth.AuthTokenResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.auth.IssuedTokens;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;

import java.time.Duration;

/**
 * Shared cookie and cache-control builders for authentication controllers.
 */
final class AuthCookies {

    private AuthCookies() {
    }

    /** Builds a token response with the refreshed HttpOnly cookie and no-store caching. */
    static ResponseEntity<BaseResponse<AuthTokenResponse>> tokenResponse(
            AuthProperties authProperties, IssuedTokens tokens, String message) {
        ResponseCookie refreshCookie = refreshCookie(authProperties, tokens.refreshToken())
                .maxAge(tokens.refreshTtl())
                .build();
        return noStore()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(BaseResponse.ok(message, tokens.body()));
    }

    /** Builds a zero-max-age cookie that clears the refresh token in the browser. */
    static ResponseCookie expiredRefreshCookie(AuthProperties authProperties) {
        return refreshCookie(authProperties, "").maxAge(Duration.ZERO).build();
    }

    /** Starts a {@code Cache-Control: no-store} 200 OK response builder. */
    static ResponseEntity.BodyBuilder noStore() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore());
    }

    /** Builds the base HttpOnly Strict refresh cookie scoped to authentication endpoints. */
    private static ResponseCookie.ResponseCookieBuilder refreshCookie(AuthProperties authProperties, String value) {
        return ResponseCookie.from(AuthConstants.REFRESH_COOKIE_NAME, value)
                .httpOnly(true)
                .secure(authProperties.cookieSecure())
                .sameSite("Strict")
                .path(AuthConstants.REFRESH_COOKIE_PATH);
    }
}
