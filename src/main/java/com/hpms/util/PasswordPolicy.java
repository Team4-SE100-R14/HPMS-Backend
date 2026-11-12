package com.hpms.util;

/**
 * Password rules from REQ-AUTH-01: at least 8 characters with an uppercase letter, a lowercase letter,
 * a digit and a special character. An upper bound keeps the slow Argon2id hash from being used to burn CPU
 * with enormous inputs.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;

    public static final String REQUIREMENTS_MESSAGE =
            "Mật khẩu phải có từ " + MIN_LENGTH + " đến " + MAX_LENGTH
                    + " ký tự, gồm chữ hoa, chữ thường, chữ số và ký tự đặc biệt";

    private PasswordPolicy() {
    }

    public static boolean isValid(String password) {
        if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            return false;
        }
        boolean upper = false;
        boolean lower = false;
        boolean digit = false;
        boolean special = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isUpperCase(c)) {
                upper = true;
            } else if (Character.isLowerCase(c)) {
                lower = true;
            } else if (Character.isDigit(c)) {
                digit = true;
            } else if (!Character.isWhitespace(c) && !Character.isLetter(c)) {
                special = true;
            }
        }
        return upper && lower && digit && special;
    }
}
