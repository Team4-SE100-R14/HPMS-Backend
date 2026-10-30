package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Base runtime exception wrapping a domain {@link BaseErrorCode}.
 */
public class BaseException extends RuntimeException {

    private final String code;
    private final HttpStatus httpStatus;

    public BaseException(BaseErrorCode errorCode) {
        super(errorCode.message());
        this.code = errorCode.code();
        this.httpStatus = errorCode.httpStatus();
    }

    public BaseException(BaseErrorCode errorCode, String customMessage) {
        super(customMessage);
        this.code = errorCode.code();
        this.httpStatus = errorCode.httpStatus();
    }

    public BaseException(BaseErrorCode errorCode, Throwable cause) {
        super(errorCode.message(), cause);
        this.code = errorCode.code();
        this.httpStatus = errorCode.httpStatus();
    }

    public BaseException(BaseErrorCode errorCode, String customMessage, Throwable cause) {
        super(customMessage, cause);
        this.code = errorCode.code();
        this.httpStatus = errorCode.httpStatus();
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public int getStatus() {
        return httpStatus != null ? httpStatus.value() : HttpStatus.BAD_REQUEST.value();
    }
}

