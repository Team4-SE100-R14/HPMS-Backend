package com.hpms.enums;

/**
 * The two groups of people who log in, each at a route of its own so that each can be limited separately: the staff of
 * the hospital, and the patients of the web portal. A group accepts the accounts whose role belongs to it.
 */
public enum LoginAudience {

    /** Doctors, nurses, receptionists, technicians and administrators. */
    STAFF,

    /** Patients. */
    PATIENT;

    /** @return {@code true} when an account with this role may log in through the route of this group */
    public boolean accepts(String role) {
        return switch (this) {
            case STAFF -> Role.isStaffRole(role);
            case PATIENT -> Role.PATIENT.is(role);
        };
    }
}
