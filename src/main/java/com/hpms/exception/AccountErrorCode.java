package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Account management error codes (staff accounts, patient accounts).
 */
public enum AccountErrorCode implements BaseErrorCode {

    STAFF_NOT_FOUND("ACC_001", "Không tìm thấy nhân viên", HttpStatus.NOT_FOUND),
    PHONE_ALREADY_USED("ACC_002", "Số điện thoại đã được sử dụng bởi nhân viên khác", HttpStatus.CONFLICT),
    CITIZEN_ID_ALREADY_USED("ACC_003", "Số CCCD đã được sử dụng bởi nhân viên khác", HttpStatus.CONFLICT),
    ROLE_NOT_ALLOWED("ACC_004",
            "Vai trò không hợp lệ: chỉ được tạo Bác sĩ, Điều dưỡng, Kỹ thuật viên cận lâm sàng hoặc Nhân viên tiếp đón",
            HttpStatus.BAD_REQUEST),
    DEPARTMENT_NOT_FOUND("ACC_005", "Khoa/phòng không tồn tại hoặc đã ngừng hoạt động", HttpStatus.BAD_REQUEST),
    SELF_MANAGEMENT_FORBIDDEN("ACC_006",
            "Quản trị viên không được tự thực hiện thao tác này trên chính tài khoản của mình", HttpStatus.FORBIDDEN),
    ACCOUNT_ALREADY_LOCKED("ACC_007", "Tài khoản đã bị khoá", HttpStatus.CONFLICT),
    ACCOUNT_NOT_LOCKED("ACC_008", "Tài khoản không ở trạng thái bị khoá", HttpStatus.CONFLICT),
    STAFF_HAS_NO_ACCOUNT("ACC_009", "Nhân viên chưa có tài khoản đăng nhập", HttpStatus.CONFLICT),
    NOTHING_TO_UPDATE("ACC_010", "Không có thông tin nào cần cập nhật", HttpStatus.BAD_REQUEST),
    REASON_TOO_SHORT("ACC_011", "Lý do giải trình phải có độ dài tối thiểu 10 ký tự", HttpStatus.BAD_REQUEST),
    REGISTRATION_REJECTED("ACC_012",
            "Thông tin không khớp với hồ sơ bệnh nhân hoặc hồ sơ đã có tài khoản. "
                    + "Vui lòng kiểm tra lại hoặc liên hệ quầy tiếp đón.", HttpStatus.UNPROCESSABLE_ENTITY),
    TOO_MANY_ATTEMPTS("ACC_013", "Bạn đã thử quá nhiều lần. Vui lòng thử lại sau.", HttpStatus.TOO_MANY_REQUESTS),
    RATE_LIMITER_UNAVAILABLE("ACC_014",
            "Hệ thống tạm thời không thể xử lý yêu cầu này. Vui lòng thử lại sau.", HttpStatus.SERVICE_UNAVAILABLE),
    PATIENT_HAS_NO_ACCOUNT("ACC_015", "Bệnh nhân chưa có tài khoản đăng nhập", HttpStatus.CONFLICT),
    DEPARTMENT_ROLE_MISMATCH("ACC_016", "Khoa/phòng được chọn không phù hợp với vai trò nhân viên",
            HttpStatus.BAD_REQUEST);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    AccountErrorCode(String code, String message, HttpStatus httpStatus) {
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
