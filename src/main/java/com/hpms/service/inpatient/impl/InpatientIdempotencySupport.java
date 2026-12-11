package com.hpms.service.inpatient.impl;

import com.hpms.constant.ClinicalConstants;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.util.SecretTokenUtil;

import java.util.regex.Pattern;

/** Shared idempotency key validation and length-prefixed SHA-256 request fingerprinting for inpatient commands. */
final class InpatientIdempotencySupport {

    private static final Pattern IDEMPOTENCY_KEY_FORMAT = Pattern.compile(ClinicalConstants.IDEMPOTENCY_KEY_PATTERN);

    private InpatientIdempotencySupport() {
    }

    /** A key must be sent, and must have the shape every idempotent operation of the system accepts. */
    static void requireWellFormedKey(String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY_FORMAT.matcher(idempotencyKey).matches()) {
            throw new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
    }

    /** SHA-256 of what the request asks for. Each part is written with its length, so no two requests read alike. */
    static String fingerprintOf(String... parts) {
        StringBuilder content = new StringBuilder();
        for (String part : parts) {
            content.append(part == null ? "-" : part.length() + ":" + part);
        }
        return SecretTokenUtil.sha256Hex(content.toString());
    }
}
