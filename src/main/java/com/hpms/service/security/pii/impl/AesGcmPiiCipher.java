package com.hpms.service.security.pii.impl;

import com.hpms.exception.PiiDecryptionException;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.util.AesGcmCipher;

/**
 * AES-256-GCM with a single data key held in memory. The stored form is the plain output of
 * {@link AesGcmCipher} ({@code base64(iv||ciphertext||tag)}); base64 never contains {@code ':'}, so a
 * key id prefix can be added later for rotation without having to re-encrypt what is already stored.
 *
 * <p>There is no key rotation: changing the key makes every stored value unreadable.
 */
public class AesGcmPiiCipher implements PiiCipher {

    private final AesGcmCipher cipher;

    /** @param key the 32-byte AES-256 key */
    public AesGcmPiiCipher(byte[] key) {
        this.cipher = new AesGcmCipher(key);
    }

    @Override
    public String encrypt(String plaintext) {
        return plaintext == null ? null : cipher.encrypt(plaintext);
    }

    @Override
    public String decrypt(String ciphertext) {
        if (ciphertext == null) {
            return null;
        }
        try {
            return cipher.decrypt(ciphertext);
        } catch (IllegalStateException | IllegalArgumentException e) {
            // The message and cause stay generic on purpose: nothing about the value or the key leaks.
            throw new PiiDecryptionException("Stored value could not be decrypted", e);
        }
    }
}
