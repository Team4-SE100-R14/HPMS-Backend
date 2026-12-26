-- Widen medical_staff.address to accommodate AES-256-GCM ciphertext of 255-character multi-byte UTF-8 Vietnamese
-- addresses without overflowing VARCHAR(500) (PO-05).
ALTER TABLE medical_staff
    ALTER COLUMN address TYPE VARCHAR(1500);
