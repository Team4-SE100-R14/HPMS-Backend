package com.hpms.dto.request.auth;


/**
 * Optional body of the logout call.
 *
 * @param allDevices {@code true} ends every active session of the user; absent or {@code false}
 *                   ends only the session of the presented token
 */
public record LogoutRequest(Boolean allDevices) {

    public boolean endAllDevices() {
        return Boolean.TRUE.equals(allDevices);
    }
}
