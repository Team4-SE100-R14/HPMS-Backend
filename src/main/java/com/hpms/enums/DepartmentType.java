package com.hpms.enums;

/**
 * Valid categories of hospital departments stored in {@code department.department_type}.
 */
public enum DepartmentType {
    EMERGENCY,
    OUTPATIENT,
    INPATIENT,
    PARACLINICAL,
    ADMINISTRATIVE,
    OTHER;

    public static boolean isValid(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            valueOf(value.strip().toUpperCase());
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static String normalize(String value) {
        return value == null ? null : value.strip().toUpperCase();
    }
}
