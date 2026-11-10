package com.hpms.service.security.pii;

import com.hpms.enums.PiiField;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * Deterministic keyed hash (HMAC-SHA256, hex) of a PII value: lets the database enforce
 * uniqueness and answer "find the record with exactly this CCCD/phone" without decrypting
 * anything. The key is separate from the encryption keys and must stay secret, because identifiers
 * such as phone numbers have so few possible values that an unkeyed hash could be brute-forced.
 */
public class PiiBlindIndex {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public PiiBlindIndex(byte[] keyBytes) {
        this.key = new SecretKeySpec(keyBytes, ALGORITHM);
    }

    /** @return 64 lowercase hex characters, or {@code null} for a {@code null} value */
    public String hash(PiiField field, String value) {
        if (value == null) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal((field.name() + ':' + value.strip()).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Blind index computation failed", e);
        }
    }
}
