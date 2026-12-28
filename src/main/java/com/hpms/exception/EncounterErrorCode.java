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
    ENCOUNTER_ALREADY_TAKEN("ENC_006",
            "Bệnh nhân này đã được bác sĩ khác tiếp nhận.", HttpStatus.CONFLICT),
    ENCOUNTER_NOT_WAITING("ENC_007",
            "Lượt khám này không còn ở trạng thái chờ khám.", HttpStatus.CONFLICT),
    DOCTOR_ALREADY_EXAMINING("ENC_008",
            "Bạn đang khám một bệnh nhân khác. Vui lòng hoàn tất lượt khám đó trước khi gọi bệnh nhân mới.",
            HttpStatus.CONFLICT),
    DOCTOR_PROFILE_MISSING("ENC_009",
            "Tài khoản chưa có hồ sơ nhân viên y tế nên chưa thể khám bệnh. Vui lòng liên hệ Quản trị viên.",
            HttpStatus.FORBIDDEN),
    ALLERGY_ALREADY_RECORDED("ENC_010",
            "Dị ứng với hoạt chất này đã được ghi nhận ở mức độ tương đương hoặc nặng hơn.", HttpStatus.CONFLICT),
    MEDICAL_HISTORY_ALREADY_RECORDED("ENC_011",
            "Bệnh này đã có trong tiền sử của bệnh nhân.", HttpStatus.CONFLICT),
    HEALTH_RECORD_LOCKED("ENC_012",
            "Hồ sơ sức khỏe của bệnh nhân đã bị khóa nên không thể tiếp nhận lượt khám mới hoặc thay đổi dữ liệu y khoa.",
            HttpStatus.CONFLICT),
    HEALTH_RECORD_ENTRY_NOT_FOUND("ENC_013",
            "Không tìm thấy mục này trong hồ sơ của bệnh nhân, hoặc mục đã ngưng áp dụng.", HttpStatus.NOT_FOUND),
    ACTIVE_INPATIENT_EXISTS("ENC_014",
            "Bệnh nhân đang có bệnh án nội trú hoạt động. Không thể tiếp nhận khám ngoại trú trước khi xuất viện.",
            HttpStatus.CONFLICT);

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
