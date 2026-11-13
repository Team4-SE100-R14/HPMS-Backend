package com.hpms.entity.converter;

import com.hpms.exception.PiiDecryptionException;
import com.hpms.service.security.pii.PiiCipher;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/**
 * Encrypts a column on its way to the database and decrypts it on its way back, so the entity always holds the
 * plaintext and the table never does: no code path, present or future, can store a value annotated with this
 * converter in the clear. Use it for PII that is only displayed, never searched. Anything that must be found by
 * its exact value needs a blind index as well (see {@code PiiProtector}).
 *
 * <p>A stored value that does not decrypt is a row written before the column was protected. It is read as it
 * stands, so the application keeps working until {@code PiiBackfillService} has encrypted it, and is encrypted on
 * the next write.
 */
@Converter
@Component
public class PiiStringConverter implements AttributeConverter<String, String> {

    private final PiiCipher cipher;

    public PiiStringConverter(PiiCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String convertToDatabaseColumn(String plaintext) {
        return cipher.encrypt(plaintext);
    }

    @Override
    public String convertToEntityAttribute(String stored) {
        if (stored == null) {
            return null;
        }
        try {
            return cipher.decrypt(stored);
        } catch (PiiDecryptionException legacyPlaintext) {
            return stored;
        }
    }
}
