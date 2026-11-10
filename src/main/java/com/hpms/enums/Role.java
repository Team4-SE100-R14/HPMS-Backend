package com.hpms.enums;

import java.util.EnumSet;
import java.util.Set;

/**
 * Roles of a {@code user_account}. The enum name is the value stored in {@code user_account.role} and in the
 * {@code role} claim of the access token, and Spring Security prefixes it with {@code ROLE_}.
 */
public enum Role {
    ADMIN,
    DOCTOR,
    NURSE,
    PARACLINICAL_TECHNICIAN,
    RECEPTIONIST,
    PATIENT;

    /** Roles an administrator may give to a new staff account (an administrator cannot create another one). */
    private static final Set<Role> CREATABLE_STAFF = EnumSet.of(DOCTOR, NURSE, PARACLINICAL_TECHNICIAN, RECEPTIONIST);

    /** @return {@code true} when {@code value} is exactly the name of this role */
    public boolean is(String value) {
        return name().equals(value);
    }

    /** @return {@code true} when {@code value} names a hospital staff role, that is any role except patient */
    public static boolean isStaffRole(String value) {
        return value != null && !PATIENT.is(value) && isRole(value);
    }

    /** @return {@code true} when an administrator may create a staff account with the role named {@code value} */
    public static boolean isCreatableStaffRole(String value) {
        return CREATABLE_STAFF.stream().anyMatch(role -> role.is(value));
    }

    private static boolean isRole(String value) {
        for (Role role : values()) {
            if (role.is(value)) {
                return true;
            }
        }
        return false;
    }
}
