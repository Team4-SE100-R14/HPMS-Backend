package com.hpms.service.security.pii;

import com.hpms.enums.PiiField;
import com.hpms.exception.PiiDecryptionException;
import org.springframework.stereotype.Component;

/**
 * Single entry point for writing and revealing PII: produces every stored form of a value in one
 * call, so services cannot encrypt a value yet forget its blind index. Nothing derived from a value in the clear,
 * such as a partly hidden copy, is ever stored.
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
        return new ProtectedPii(cipher.encrypt(value), blindIndex.hash(field, value));
    }

    /** Encrypts a value that needs no blind index (an address); {@code null} stays {@code null}. */
    public String encrypt(String plaintext) {
        return cipher.encrypt(plaintext);
    }

    /** Blind index to search with; use it where a user supplies a full value to look records up. */
    public String searchHash(PiiField field, String plaintext) {
        return blindIndex.hash(field, plaintext);
    }

    /**
     * The partly hidden form of a stored value (for example {@code 079xxxxxx123}), worked out each time it is shown
     * because it is never stored. A value that does not decrypt is a row written before PII was protected: it is
     * masked as it stands, and a real ciphertext masked this way is just a run of {@code x}.
     *
     * @return {@code null} for a {@code null} value
     */
    public String maskedView(PiiField field, String stored) {
        if (stored == null) {
            return null;
        }
        String plaintext;
        try {
            plaintext = cipher.decrypt(stored);
        } catch (PiiDecryptionException legacyPlaintext) {
            plaintext = stored;
        }
        return PiiMasker.mask(field, plaintext);
    }

    /** Plaintext of a stored ciphertext. Callers must audit the access and must never log the result. */
    public String reveal(String ciphertext) {
        return cipher.decrypt(ciphertext);
    }
}
