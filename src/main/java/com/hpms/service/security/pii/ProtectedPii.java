package com.hpms.service.security.pii;

/**
 * What gets stored for one PII attribute: the ciphertext, its blind index and (for display-masked
 * fields) the masked text. Every component is {@code null} when the attribute was not supplied.
 */
public record ProtectedPii(String ciphertext, String hash, String masked) {

    public static final ProtectedPii EMPTY = new ProtectedPii(null, null, null);
}
