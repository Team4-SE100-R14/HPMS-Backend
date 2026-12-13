package com.hpms.config;

import com.hpms.constant.AuthConstants;
import com.hpms.exception.AuthErrorCode;
import com.hpms.service.security.workstation.WorkstationLockStore;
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
 * Blocks authenticated requests whose session is temporarily locked at a workstation (UC-AUTH-04),
 * allowing only unlock, lock-status and logout endpoints until unlocked.
 */
class WorkstationLockFilter extends OncePerRequestFilter {

    private static final String PATH_UNLOCK = "/api/v1/auth/workstation/unlock";
    private static final String PATH_STATUS = "/api/v1/auth/workstation/status";
    private static final String PATH_LOGOUT = "/api/v1/auth/logout";

    private final WorkstationLockStore lockStore;

    /** Creates the filter wired into {@link SecurityConfig} after bearer token authentication. */
    WorkstationLockFilter(WorkstationLockStore lockStore) {
        this.lockStore = lockStore;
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
            if (AuthConstants.TOKEN_TYPE_ACCESS.equals(tokenType)
                    && sessionId != null
                    && lockStore.isSessionLocked(sessionId)) {
                JsonAuthErrorHandler.writeError(response, HttpStatus.LOCKED,
                        AuthErrorCode.WORKSTATION_LOCKED, AuthErrorCode.WORKSTATION_LOCKED.message());
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
