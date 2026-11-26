package com.hpms.enums;

import com.hpms.constant.AuthConstants;

/**
 * The two groups of people who log in, each at a route of its own so that each can be limited separately: the staff of
 * the hospital, and the patients of the web portal. A group accepts the accounts whose role belongs to it.
 */
public enum LoginAudience {

    /** Doctors, nurses, receptionists, technicians and administrators. */
    STAFF(AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS_STAFF),

    /** Patients. */
    PATIENT(AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS_PATIENT);

    private final int maxFailedAttempts;

    LoginAudience(int maxFailedAttempts) {
        this.maxFailedAttempts = maxFailedAttempts;
    }

    /** @return how many consecutive failed attempts lock an account of this group */
    public int maxFailedAttempts() {
        return maxFailedAttempts;
    }

    /** @return the group an account with this role belongs to: patients, or else the staff */
    public static LoginAudience ofRole(String role) {
        return Role.PATIENT.is(role) ? PATIENT : STAFF;
    }

    /** @return {@code true} when an account with this role may log in through the route of this group */
    public boolean accepts(String role) {
        return switch (this) {
            case STAFF -> Role.isStaffRole(role);
            case PATIENT -> Role.PATIENT.is(role);
        };
    }
}
