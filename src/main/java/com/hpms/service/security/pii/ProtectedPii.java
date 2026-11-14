package com.hpms.service.security.pii;

/**
 * What gets stored for one PII attribute: the ciphertext and its blind index. Every component is {@code null} when
 * the attribute was not supplied. The display-masked form is never stored (see {@link PiiProtector#maskedView}).
 */
public record ProtectedPii(String ciphertext, String hash) {

    public static final ProtectedPii EMPTY = new ProtectedPii(null, null);
}
