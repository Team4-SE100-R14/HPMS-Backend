package com.hpms.service.auth;

import com.hpms.dto.response.auth.WorkstationLockStatusResponse;

/**
 * Manages temporary workstation screen locking and password-based unlocking (UC-AUTH-04).
 */
public interface WorkstationLockService {

    /** Locks the active workstation session for a staff user and records an audit event. */
    WorkstationLockStatusResponse lock(String userId, String sessionId, String role);

    /** Returns the current workstation lock status resolved from a JWT session or refresh cookie. */
    WorkstationLockStatusResponse status(String jwtUserId, String jwtSessionId, String refreshToken);

    /** Verifies the staff password to unlock the workstation and issues rotated session tokens. */
    IssuedTokens unlock(String jwtUserId, String jwtSessionId, String refreshToken, String password);
}
