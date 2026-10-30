package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * System-level technical and infrastructure error codes for HPMS.
 */
public enum SystemErrorCode implements BaseErrorCode {

    INTERNAL_ERROR("SYS_001", "An unexpected internal error occurred", HttpStatus.INTERNAL_SERVER_ERROR),
    VALIDATION_ERROR("SYS_002", "Validation failed", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND("SYS_003", "Resource not found", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED("SYS_004", "HTTP method not supported", HttpStatus.METHOD_NOT_ALLOWED),
    DATABASE_ERROR("SYS_005", "Database operation failed", HttpStatus.INTERNAL_SERVER_ERROR),
    INVALID_PARAMETER("SYS_006", "Invalid parameter provided", HttpStatus.BAD_REQUEST),
    RESOURCE_CONFLICT("SYS_007", "Resource conflict or duplicate entry", HttpStatus.CONFLICT),
    UNAUTHORIZED("SYS_008", "Authentication required or invalid credentials", HttpStatus.UNAUTHORIZED),
    FORBIDDEN("SYS_009", "Access denied: Insufficient permissions", HttpStatus.FORBIDDEN),
    RATE_LIMIT_EXCEEDED("SYS_010", "Too many requests. Please slow down.", HttpStatus.TOO_MANY_REQUESTS),
    MALFORMED_REQUEST("SYS_011", "Malformed or unreadable request payload", HttpStatus.BAD_REQUEST),
    UNSUPPORTED_MEDIA_TYPE("SYS_012", "Unsupported media type", HttpStatus.UNSUPPORTED_MEDIA_TYPE);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    SystemErrorCode(String code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }

    @Override
    public HttpStatus httpStatus() {
        return httpStatus;
    }
}

