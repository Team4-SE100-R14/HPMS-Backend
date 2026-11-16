package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Visit reception and queue error codes (UC-ADM-03).
 */
public enum EncounterErrorCode implements BaseErrorCode {

    OPEN_ENCOUNTER_EXISTS("ENC_001",
            "Bệnh nhân đã có một lượt khám đang chờ hoặc đang thực hiện. Vui lòng hoàn tất lượt khám đó trước.",
            HttpStatus.CONFLICT),
    HEALTH_RECORD_MISSING("ENC_002",
            "Bệnh nhân chưa có hồ sơ sức khỏe nên chưa thể tiếp nhận. Vui lòng liên hệ Quản trị viên.",
            HttpStatus.CONFLICT),
    QUEUE_DEPARTMENT_UNAVAILABLE("ENC_003",
            "Khoa tiếp nhận hiện không khả dụng. Vui lòng liên hệ Quản trị viên.", HttpStatus.SERVICE_UNAVAILABLE),
    QUEUE_BUSY("ENC_004",
            "Hệ thống đang bận do nhiều lượt tiếp nhận cùng lúc. Vui lòng thử lại sau ít phút.",
            HttpStatus.SERVICE_UNAVAILABLE),
    QUEUE_DEPARTMENT_FORBIDDEN("ENC_005",
            "Bạn không có quyền xem hàng đợi của khoa này.", HttpStatus.FORBIDDEN),
    CODE_RED_RATE_LIMITED("ENC_006",
            "Bạn đã kích hoạt Code Red quá nhiều lần trong thời gian ngắn. Vui lòng thử lại sau ít phút.",
            HttpStatus.TOO_MANY_REQUESTS),
    IDENTITY_ALREADY_COMPLETED("ENC_007",
            "Danh tính của bệnh nhân này đã được bổ sung trước đó.", HttpStatus.CONFLICT),
    CODE_RED_VISIT_NOT_FOUND("ENC_008",
            "Không tìm thấy lượt khám Code Red.", HttpStatus.NOT_FOUND),
    CODE_RED_FORBIDDEN("ENC_009",
            "Chỉ nhân viên tiếp đón hoặc điều dưỡng khoa Cấp cứu mới được kích hoạt Code Red.", HttpStatus.FORBIDDEN);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    EncounterErrorCode(String code, String message, HttpStatus httpStatus) {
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
