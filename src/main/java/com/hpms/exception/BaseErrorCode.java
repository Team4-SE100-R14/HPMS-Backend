package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Base contract for application error codes in HPMS.
 * Ensures every error has a distinct alphanumeric code, default message, and mapped HTTP status.
 */
public interface BaseErrorCode {

    String code();

    String message();

    HttpStatus httpStatus();
}

