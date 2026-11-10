package com.hpms.enums;

/**
 * Status of an account as shown to administrators. It is derived from {@code user_account.is_active}.
 */
public enum AccountStatus {
    ACTIVE,
    LOCKED;

    public static AccountStatus of(boolean active) {
        return active ? ACTIVE : LOCKED;
    }

    public boolean is(String value) {
        return name().equals(value);
    }

    /** @return {@code true} when {@code value} is the name of a status */
    public static boolean isValid(String value) {
        for (AccountStatus status : values()) {
            if (status.is(value)) {
                return true;
            }
        }
        return false;
    }
}
