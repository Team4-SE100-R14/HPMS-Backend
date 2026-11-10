package com.hpms.service.security.pii;

import com.hpms.enums.PiiField;
import org.springframework.stereotype.Component;

/**
 * Single entry point for writing and revealing PII: produces every stored form of a value in one
 * call, so services cannot encrypt a value yet forget its blind index or masked copy.
 */
@Component
public class PiiProtector {

    private final PiiCipher cipher;
    private final PiiBlindIndex blindIndex;

    public PiiProtector(PiiCipher cipher, PiiBlindIndex blindIndex) {
        this.cipher = cipher;
        this.blindIndex = blindIndex;
    }

    /** Stored forms of the value; a {@code null} or blank value yields {@link ProtectedPii#EMPTY}. */
    public ProtectedPii protect(PiiField field, String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return ProtectedPii.EMPTY;
        }
        String value = plaintext.strip();
        return new ProtectedPii(
                cipher.encrypt(value),
                blindIndex.hash(field, value),
                field.isMasked() ? PiiMasker.mask(field, value) : null);
    }

    /** Blind index to search with; use it where a user supplies a full value to look records up. */
    public String searchHash(PiiField field, String plaintext) {
        return blindIndex.hash(field, plaintext);
    }

    /** Plaintext of a stored ciphertext. Callers must audit the access and must never log the result. */
    public String reveal(String ciphertext) {
        return cipher.decrypt(ciphertext);
    }
}
