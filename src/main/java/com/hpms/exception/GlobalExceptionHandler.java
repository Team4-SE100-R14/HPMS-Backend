package com.hpms.exception;

import com.hpms.dto.response.common.BaseResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.HashMap;
import java.util.Map;

/**
 * Centralized exception handler capturing application exceptions and formatting
 * standard BaseResponse payloads with domain error codes.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BaseException.class)
    public ResponseEntity<BaseResponse<Object>> handleBaseException(BaseException ex) {
        log.warn("Application exception: [{}] - {}", ex.getCode(), ex.getMessage());
        BaseResponse<Object> response = BaseResponse.error(
                ex.getStatus(),
                ex.getMessage(),
                ex.getCode()
        );
        return ResponseEntity
                .status(ex.getHttpStatus() != null ? ex.getHttpStatus() : HttpStatus.BAD_REQUEST)
                .body(response);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<BaseResponse<Object>> handleAccessDeniedException(AccessDeniedException ex) {
        log.warn("Access denied: {}", ex.getMessage());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.FORBIDDEN.value(),
                SystemErrorCode.FORBIDDEN.message(),
                SystemErrorCode.FORBIDDEN.code()
        );
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<BaseResponse<Object>> handleAuthenticationException(AuthenticationException ex) {
        log.warn("Authentication required: {}", ex.getMessage());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.UNAUTHORIZED.value(),
                SystemErrorCode.UNAUTHORIZED.message(),
                SystemErrorCode.UNAUTHORIZED.code()
        );
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<BaseResponse<Map<String, String>>> handleValidationException(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.put(error.getField(), error.getDefaultMessage() != null ? error.getDefaultMessage() : "Giá trị không hợp lệ");
        }
        String firstMessage = errors.values().stream().findFirst().orElse(SystemErrorCode.VALIDATION_ERROR.message());
        log.warn("Validation failed: {}", errors);

        BaseResponse<Map<String, String>> response = BaseResponse.error(
                HttpStatus.BAD_REQUEST.value(),
                firstMessage,
                SystemErrorCode.VALIDATION_ERROR.code(),
                errors
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<BaseResponse<Map<String, String>>> handleBindException(BindException ex) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.put(error.getField(), error.getDefaultMessage() != null ? error.getDefaultMessage() : "Giá trị không hợp lệ");
        }
        String firstMessage = errors.values().stream().findFirst().orElse(SystemErrorCode.VALIDATION_ERROR.message());
        log.warn("Binding failed: {}", errors);

        BaseResponse<Map<String, String>> response = BaseResponse.error(
                HttpStatus.BAD_REQUEST.value(),
                firstMessage,
                SystemErrorCode.VALIDATION_ERROR.code(),
                errors
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /** A required query parameter that the request leaves out. */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<BaseResponse<Object>> handleMissingParameter(MissingServletRequestParameterException ex) {
        log.warn("Missing parameter '{}'", ex.getParameterName());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.BAD_REQUEST.value(),
                "Thiếu tham số bắt buộc '" + ex.getParameterName() + "'",
                SystemErrorCode.INVALID_PARAMETER.code()
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /** A path or query parameter of the wrong type, such as an unknown enum value. The value itself is not echoed. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<BaseResponse<Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Invalid value for parameter '{}'", ex.getName());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.BAD_REQUEST.value(),
                "Giá trị của tham số '" + ex.getName() + "' không hợp lệ",
                SystemErrorCode.INVALID_PARAMETER.code()
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<BaseResponse<Object>> handleMessageNotReadable(HttpMessageNotReadableException ex) {
        log.warn("Malformed HTTP request body: {}", ex.getMessage());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.BAD_REQUEST.value(),
                SystemErrorCode.MALFORMED_REQUEST.message(),
                SystemErrorCode.MALFORMED_REQUEST.code()
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<BaseResponse<Object>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        log.warn("HTTP method not supported: {}", ex.getMessage());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.METHOD_NOT_ALLOWED.value(),
                ex.getMessage(),
                SystemErrorCode.METHOD_NOT_ALLOWED.code()
        );
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(response);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<BaseResponse<Object>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        log.warn("Media type not supported: {}", ex.getMessage());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(),
                ex.getMessage(),
                SystemErrorCode.UNSUPPORTED_MEDIA_TYPE.code()
        );
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).body(response);
    }

    /** Another request changed the same row first: the caller reads the new state and tries again. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<BaseResponse<Object>> handleOptimisticLockingFailure(OptimisticLockingFailureException ex) {
        log.warn("Concurrent update refused: {}", ex.getMessage());
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.CONFLICT.value(),
                "Dữ liệu vừa được một yêu cầu khác cập nhật. Vui lòng thử lại.",
                SystemErrorCode.RESOURCE_CONFLICT.code()
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<BaseResponse<Object>> handleGenericException(Exception ex) {
        log.error("Unhandled internal server exception: ", ex);
        BaseResponse<Object> response = BaseResponse.error(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                SystemErrorCode.INTERNAL_ERROR.message(),
                SystemErrorCode.INTERNAL_ERROR.code()
        );
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
    }
}
