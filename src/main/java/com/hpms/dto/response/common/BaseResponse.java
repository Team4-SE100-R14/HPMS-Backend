package com.hpms.dto.response.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.hpms.exception.BaseErrorCode;

import java.time.Instant;
import java.util.List;

/**
 * Standard uniform response envelope for HPMS APIs handling both success and error outcomes.
 * Includes optional pagination metadata for list endpoints.
 *
 * @param <T> payload type
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"timestamp", "status", "success", "errorCode", "message", "data", "pagination"})
public record BaseResponse<T>(
        Instant timestamp,
        int status,
        boolean success,
        String errorCode,
        String message,
        T data,
        PaginationMeta pagination
) {

    // --- Success factories ---

    public static BaseResponse<Void> ok(String message) {
        return new BaseResponse<>(Instant.now(), 200, true, null, message, null, null);
    }

    public static <T> BaseResponse<T> ok(T data) {
        return new BaseResponse<>(Instant.now(), 200, true, null, "Success", data, null);
    }

    public static <T> BaseResponse<T> ok(String message, T data) {
        return new BaseResponse<>(Instant.now(), 200, true, null, message, data, null);
    }

    public static <T> BaseResponse<T> created(String message, T data) {
        return new BaseResponse<>(Instant.now(), 201, true, null, message, data, null);
    }

    // --- Paginated Success factories ---

    public static <T> BaseResponse<List<T>> okPaged(List<T> data, PaginationMeta pagination) {
        return new BaseResponse<>(Instant.now(), 200, true, null, "Success", data, pagination);
    }

    public static <T> BaseResponse<List<T>> okPaged(String message, List<T> data, PaginationMeta pagination) {
        return new BaseResponse<>(Instant.now(), 200, true, null, message, data, pagination);
    }

    // --- Failure factories ---

    public static <T> BaseResponse<T> error(int status, String message) {
        return new BaseResponse<>(Instant.now(), status, false, null, message, null, null);
    }

    public static <T> BaseResponse<T> error(int status, String message, String errorCode) {
        return new BaseResponse<>(Instant.now(), status, false, errorCode, message, null, null);
    }

    public static <T> BaseResponse<T> error(int status, String message, String errorCode, T data) {
        return new BaseResponse<>(Instant.now(), status, false, errorCode, message, data, null);
    }

    public static <T> BaseResponse<T> error(BaseErrorCode errorCode) {
        return new BaseResponse<>(
                Instant.now(),
                errorCode.httpStatus().value(),
                false,
                errorCode.code(),
                errorCode.message(),
                null,
                null
        );
    }

    public static <T> BaseResponse<T> error(BaseErrorCode errorCode, String customMessage) {
        return new BaseResponse<>(
                Instant.now(),
                errorCode.httpStatus().value(),
                false,
                errorCode.code(),
                customMessage,
                null,
                null
        );
    }

    public static <T> BaseResponse<T> error(BaseErrorCode errorCode, String customMessage, T data) {
        return new BaseResponse<>(
                Instant.now(),
                errorCode.httpStatus().value(),
                false,
                errorCode.code(),
                customMessage,
                data,
                null
        );
    }
}
