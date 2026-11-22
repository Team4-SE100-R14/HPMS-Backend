package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * System-level technical and infrastructure error codes for HPMS.
 */
public enum SystemErrorCode implements BaseErrorCode {

    INTERNAL_ERROR("SYS_001", "Đã xảy ra lỗi hệ thống không mong muốn. Vui lòng thử lại sau.", HttpStatus.INTERNAL_SERVER_ERROR),
    VALIDATION_ERROR("SYS_002", "Dữ liệu không hợp lệ", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND("SYS_003", "Không tìm thấy tài nguyên", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED("SYS_004", "Phương thức HTTP không được hỗ trợ", HttpStatus.METHOD_NOT_ALLOWED),
    DATABASE_ERROR("SYS_005", "Thao tác với cơ sở dữ liệu thất bại", HttpStatus.INTERNAL_SERVER_ERROR),
    INVALID_PARAMETER("SYS_006", "Tham số không hợp lệ", HttpStatus.BAD_REQUEST),
    RESOURCE_CONFLICT("SYS_007", "Dữ liệu xung đột hoặc đã tồn tại", HttpStatus.CONFLICT),
    UNAUTHORIZED("SYS_008", "Cần đăng nhập hoặc thông tin đăng nhập không hợp lệ", HttpStatus.UNAUTHORIZED),
    FORBIDDEN("SYS_009", "Bạn không có quyền thực hiện thao tác này", HttpStatus.FORBIDDEN),
    RATE_LIMIT_EXCEEDED("SYS_010", "Bạn gửi quá nhiều yêu cầu. Vui lòng thử lại sau.", HttpStatus.TOO_MANY_REQUESTS),
    MALFORMED_REQUEST("SYS_011", "Nội dung yêu cầu sai định dạng hoặc không đọc được", HttpStatus.BAD_REQUEST),
    UNSUPPORTED_MEDIA_TYPE("SYS_012", "Định dạng nội dung không được hỗ trợ", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
    STORAGE_UNAVAILABLE("SYS_013", "Dịch vụ lưu trữ tệp tạm thời không khả dụng. Vui lòng thử lại sau.", HttpStatus.SERVICE_UNAVAILABLE);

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

