package com.hpms.config;

import com.hpms.constant.AuthConstants;
import com.hpms.exception.AuthErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.security.workstation.WorkstationLockGuard;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Blocks requests whose session has its workstation locked, leaving only unlock, lock status and logout open.
 * When the lock state cannot be read at all the request is refused rather than let through.
 */
class WorkstationLockFilter extends OncePerRequestFilter {

    private static final String PATH_UNLOCK = "/api/v1/auth/workstation/unlock";
    private static final String PATH_STATUS = "/api/v1/auth/workstation/status";
    private static final String PATH_LOGOUT = "/api/v1/auth/logout";

    private final WorkstationLockGuard lockGuard;

    /** Creates the filter wired into {@link SecurityConfig} after bearer token authentication. */
    WorkstationLockFilter(WorkstationLockGuard lockGuard) {
        this.lockGuard = lockGuard;
    }

    /** Skips requests that remain permitted even while a workstation screen is locked. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod();
        String uri = request.getRequestURI();
        return (HttpMethod.POST.matches(method) && PATH_UNLOCK.equals(uri))
                || (HttpMethod.GET.matches(method) && PATH_STATUS.equals(uri))
                || (HttpMethod.POST.matches(method) && PATH_LOGOUT.equals(uri));
    }

    /** Rejects access tokens belonging to a locked workstation session with HTTP 423 Locked. */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            Jwt jwt = jwtAuth.getToken();
            String tokenType = jwt.getClaimAsString(AuthConstants.CLAIM_TOKEN_TYPE);
            String sessionId = jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID);
            if (AuthConstants.TOKEN_TYPE_ACCESS.equals(tokenType) && sessionId != null) {
                try {
                    if (lockGuard.isLocked(sessionId)) {
                        JsonAuthErrorHandler.writeError(response, HttpStatus.LOCKED,
                                AuthErrorCode.WORKSTATION_LOCKED, AuthErrorCode.WORKSTATION_LOCKED.message());
                        return;
                    }
                } catch (AppException e) {
                    JsonAuthErrorHandler.writeError(response, HttpStatus.SERVICE_UNAVAILABLE,
                            AuthErrorCode.WORKSTATION_LOCK_UNAVAILABLE,
                            AuthErrorCode.WORKSTATION_LOCK_UNAVAILABLE.message());
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }
}
