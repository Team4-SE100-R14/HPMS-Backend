package com.hpms.exception;

/**
 * A stored PII value could not be decrypted (unknown key, tampered or legacy plaintext data).
 * Never carries the value or the key material; callers turn it into a generic error.
 */
public class PiiDecryptionException extends RuntimeException {

    public PiiDecryptionException(String message, Throwable cause) {
        super(message, cause);
    }

    public PiiDecryptionException(String message) {
        super(message);
    }
}
