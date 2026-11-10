package com.hpms.service.security.password;

import com.hpms.util.PasswordPolicy;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Generates the one-time password an administrator hands to a user. It always satisfies
 * {@link PasswordPolicy} and avoids look-alike characters (0/O, 1/l/I) because it is read out or copied
 * by hand. The user must replace it at the first login, so it is only ever shown once and never logged.
 */
@Component
public class TemporaryPasswordGenerator {

    static final int LENGTH = 16;

    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijkmnpqrstuvwxyz";
    private static final String DIGITS = "23456789";
    private static final String SPECIAL = "!@#$%&*-_=+?";
    private static final String ALL = UPPER + LOWER + DIGITS + SPECIAL;

    private final SecureRandom random = new SecureRandom();

    public String generate() {
        char[] password = new char[LENGTH];
        // One of each class first, so the policy is met by construction ...
        password[0] = pick(UPPER);
        password[1] = pick(LOWER);
        password[2] = pick(DIGITS);
        password[3] = pick(SPECIAL);
        for (int i = 4; i < LENGTH; i++) {
            password[i] = pick(ALL);
        }
        // ... then shuffled so those four are not always at the front.
        for (int i = LENGTH - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            char swap = password[i];
            password[i] = password[j];
            password[j] = swap;
        }
        String result = new String(password);
        if (!PasswordPolicy.isValid(result)) {
            throw new IllegalStateException("Generated password does not satisfy the password policy");
        }
        return result;
    }

    private char pick(String alphabet) {
        return alphabet.charAt(random.nextInt(alphabet.length()));
    }
}
