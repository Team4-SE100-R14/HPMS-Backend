package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Authentication and MFA error codes.
 */
public enum AuthErrorCode implements BaseErrorCode {

    INVALID_CREDENTIALS("AUTH_001", "Thông tin đăng nhập không hợp lệ", HttpStatus.UNAUTHORIZED),
    ACCOUNT_LOCKED("AUTH_002",
            "Tài khoản đang bị khóa tạm thời do nhập sai quá nhiều lần. Vui lòng thử lại sau 15 phút hoặc liên hệ Quản trị viên.",
            HttpStatus.LOCKED),
    ACCOUNT_DISABLED("AUTH_003", "Tài khoản đã bị vô hiệu hóa", HttpStatus.FORBIDDEN),
    MFA_SESSION_INVALID("AUTH_004",
            "Phiên xác thực không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.", HttpStatus.UNAUTHORIZED),
    MFA_CODE_INVALID("AUTH_005",
            "Mã xác thực không hợp lệ hoặc đã hết hạn. Vui lòng thử lại.", HttpStatus.UNAUTHORIZED),
    MFA_ATTEMPTS_EXCEEDED("AUTH_006",
            "Nhập sai mã xác thực quá 3 lần. Vui lòng đăng nhập lại từ đầu.", HttpStatus.UNAUTHORIZED),
    MFA_ALREADY_ENROLLED("AUTH_007", "Tài khoản đã thiết lập xác thực 2 bước", HttpStatus.CONFLICT),
    MFA_NOT_ENROLLED("AUTH_008", "Tài khoản chưa thiết lập xác thực 2 bước", HttpStatus.CONFLICT),
    MFA_SETUP_NOT_STARTED("AUTH_009",
            "Chưa khởi tạo thiết lập xác thực 2 bước hoặc phiên thiết lập đã hết hạn", HttpStatus.BAD_REQUEST),
    RECOVERY_CODE_INVALID("AUTH_010",
            "Mã khôi phục không hợp lệ hoặc đã dùng hết. Vui lòng liên hệ Quản trị viên để xác minh danh tính và đặt lại MFA.",
            HttpStatus.UNAUTHORIZED),
    REFRESH_TOKEN_INVALID("AUTH_011",
            "Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.", HttpStatus.UNAUTHORIZED),
    CURRENT_PASSWORD_INCORRECT("AUTH_012", "Mật khẩu hiện tại không đúng", HttpStatus.BAD_REQUEST),
    NEW_PASSWORD_UNCHANGED("AUTH_013", "Mật khẩu mới phải khác mật khẩu hiện tại", HttpStatus.BAD_REQUEST),
    WORKSTATION_LOCKED("AUTH_014",
            "Phiên làm việc trên máy trạm đang bị khóa. Vui lòng nhập mật khẩu để mở khóa.", HttpStatus.LOCKED),
    WORKSTATION_NOT_LOCKED("AUTH_015",
            "Máy trạm hiện không ở trạng thái khóa.", HttpStatus.CONFLICT),
    WORKSTATION_UNLOCK_INVALID("AUTH_016",
            "Mật khẩu mở khóa không chính xác. Vui lòng thử lại.", HttpStatus.UNAUTHORIZED),
    WORKSTATION_UNLOCK_ATTEMPTS_EXCEEDED("AUTH_017",
            "Nhập sai mật khẩu mở khóa quá 5 lần. Phiên làm việc đã bị hủy, vui lòng đăng nhập lại.",
            HttpStatus.UNAUTHORIZED),
    WORKSTATION_LOCK_FORBIDDEN("AUTH_018",
            "Chức năng khóa máy trạm chỉ áp dụng cho tài khoản nhân viên bệnh viện.", HttpStatus.FORBIDDEN),
    WORKSTATION_LOCK_UNAVAILABLE("AUTH_019",
            "Không kiểm tra được trạng thái khóa máy trạm. Vui lòng thử lại sau.", HttpStatus.SERVICE_UNAVAILABLE);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    AuthErrorCode(String code, String message, HttpStatus httpStatus) {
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
