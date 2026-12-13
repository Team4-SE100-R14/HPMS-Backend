package com.hpms.dto.response.auth;

/**
 * Current workstation lock status returned to authenticated staff clients (UC-AUTH-04).
 *
 * @param locked                   whether the workstation session is currently locked
 * @param failedAttempts           consecutive wrong unlock passwords recorded in this lock cycle
 * @param maxAttempts              maximum wrong unlock attempts before session revocation
 * @param inactivityTimeoutSeconds role-based inactivity threshold in seconds (10 min admin, 15 min clinical staff)
 */
public record WorkstationLockStatusResponse(
        boolean locked,
        int failedAttempts,
        int maxAttempts,
        long inactivityTimeoutSeconds
) {
}
