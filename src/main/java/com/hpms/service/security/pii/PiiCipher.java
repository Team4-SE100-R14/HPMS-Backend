package com.hpms.service.security.pii;

import com.hpms.exception.PiiDecryptionException;

/**
 * Reversible encryption of PII columns. Ciphertext is randomized, so equal plaintexts produce
 * different ciphertexts; use {@link PiiBlindIndex} for equality lookups.
 */
public interface PiiCipher {

    /** Encrypts with the active key; {@code null} stays {@code null} (optional columns). */
    String encrypt(String plaintext);

    /**
     * Decrypts with the key the value was written under; {@code null} stays {@code null}.
     *
     * @throws PiiDecryptionException if the value is malformed, tampered with or its key is unknown
     */
    String decrypt(String ciphertext);
}
