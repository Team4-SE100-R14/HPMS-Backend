package com.hpms.util;

import com.hpms.constant.AuthConstants;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Time-based One-Time Password (RFC 6238, HMAC-SHA1, 6 digits, 30 s step).
 */
public final class TotpUtil {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SECRET_BYTES = 20;
    private static final int[] POWERS_OF_TEN = {1, 10, 100, 1_000, 10_000, 100_000, 1_000_000, 10_000_000, 100_000_000};

    private TotpUtil() {
    }

    /** Generates a random 160-bit shared secret encoded as Base32. */
    public static String generateSecret() {
        byte[] bytes = new byte[SECRET_BYTES];
        RANDOM.nextBytes(bytes);
        return Base32.encode(bytes);
    }

    /** Computes the code for the 30-second step containing {@code epochSeconds}. */
    public static String generateCode(String base32Secret, long epochSeconds) {
        return codeForStep(Base32.decode(base32Secret), epochSeconds / AuthConstants.TOTP_PERIOD_SECONDS);
    }

    /**
     * Verifies a code against the current step, tolerating clock drift of
     * {@link AuthConstants#TOTP_WINDOW_STEPS} steps in each direction.
     */
    public static boolean verify(String base32Secret, String code, long epochSeconds) {
        if (code == null || code.length() != AuthConstants.TOTP_DIGITS) {
            return false;
        }
        byte[] key = Base32.decode(base32Secret);
        long currentStep = epochSeconds / AuthConstants.TOTP_PERIOD_SECONDS;
        byte[] candidate = code.getBytes(StandardCharsets.UTF_8);
        boolean matched = false;
        for (int offset = -AuthConstants.TOTP_WINDOW_STEPS; offset <= AuthConstants.TOTP_WINDOW_STEPS; offset++) {
            byte[] expected = codeForStep(key, currentStep + offset).getBytes(StandardCharsets.UTF_8);
            matched |= MessageDigest.isEqual(expected, candidate);
        }
        return matched;
    }

    /** Builds the {@code otpauth://} URI that authenticator apps consume (usually rendered as a QR code). */
    public static String buildOtpAuthUri(String issuer, String account, String base32Secret) {
        String label = encode(issuer) + ":" + encode(account);
        return "otpauth://totp/" + label
                + "?secret=" + base32Secret
                + "&issuer=" + encode(issuer)
                + "&algorithm=SHA1"
                + "&digits=" + AuthConstants.TOTP_DIGITS
                + "&period=" + AuthConstants.TOTP_PERIOD_SECONDS;
    }

    private static String codeForStep(byte[] key, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binary % POWERS_OF_TEN[AuthConstants.TOTP_DIGITS];
            return String.format("%0" + AuthConstants.TOTP_DIGITS + "d", otp);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA1 is unavailable", e);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
