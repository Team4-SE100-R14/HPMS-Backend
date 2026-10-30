package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Base custom runtime exception for HPMS application errors.
 * Bridges domain-specific error codes with HTTP response statuses.
 */
public class AppException extends BaseException {

    public AppException(BaseErrorCode errorCode) {
        super(errorCode);
    }

    public AppException(BaseErrorCode errorCode, String customMessage) {
        super(errorCode, customMessage);
    }

    public AppException(BaseErrorCode errorCode, Throwable cause) {
        super(errorCode, cause);
    }

    public AppException(BaseErrorCode errorCode, String customMessage, Throwable cause) {
        super(errorCode, customMessage, cause);
    }

    public AppException(String message) {
        super(SystemErrorCode.INTERNAL_ERROR, message);
    }

    public AppException(int status, String message) {
        super(resolveFallbackErrorCode(status), message);
    }

    public AppException(int status, String message, Throwable cause) {
        super(resolveFallbackErrorCode(status), message, cause);
    }

    private static BaseErrorCode resolveFallbackErrorCode(int status) {
        HttpStatus httpStatus = HttpStatus.resolve(status);
        if (httpStatus == null) {
            httpStatus = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return switch (httpStatus) {
            case BAD_REQUEST -> SystemErrorCode.INVALID_PARAMETER;
            case UNAUTHORIZED -> SystemErrorCode.UNAUTHORIZED;
            case FORBIDDEN -> SystemErrorCode.FORBIDDEN;
            case NOT_FOUND -> SystemErrorCode.RESOURCE_NOT_FOUND;
            case METHOD_NOT_ALLOWED -> SystemErrorCode.METHOD_NOT_ALLOWED;
            case CONFLICT -> SystemErrorCode.RESOURCE_CONFLICT;
            case TOO_MANY_REQUESTS -> SystemErrorCode.RATE_LIMIT_EXCEEDED;
            case UNSUPPORTED_MEDIA_TYPE -> SystemErrorCode.UNSUPPORTED_MEDIA_TYPE;
            default -> SystemErrorCode.INTERNAL_ERROR;
        };
    }
}

