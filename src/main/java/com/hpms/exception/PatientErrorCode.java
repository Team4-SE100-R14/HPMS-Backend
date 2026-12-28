package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Patient record and PII access error codes.
 */
public enum PatientErrorCode implements BaseErrorCode {

    PATIENT_NOT_FOUND("PAT_001", "Không tìm thấy hồ sơ bệnh nhân", HttpStatus.NOT_FOUND),
    CITIZEN_ID_ALREADY_EXISTS("PAT_002",
            "Số CCCD đã được sử dụng cho bệnh nhân khác", HttpStatus.CONFLICT),
    INSURANCE_NUMBER_ALREADY_EXISTS("PAT_009",
            "Số thẻ BHYT đã được sử dụng cho bệnh nhân khác", HttpStatus.CONFLICT),
    SEARCH_CRITERIA_INVALID("PAT_010",
            "Chỉ tìm theo một trong các tiêu chí: số CCCD, số điện thoại, hoặc họ tên (tối thiểu 2 ký tự, có thể kèm ngày sinh)",
            HttpStatus.BAD_REQUEST),
    REGISTRATION_BUSY("PAT_011",
            "Hệ thống đang bận do nhiều lượt đăng ký cùng lúc. Vui lòng thử lại sau ít phút.",
            HttpStatus.SERVICE_UNAVAILABLE),
    PII_UNMASK_FORBIDDEN("PAT_006",
            "Bạn không có quyền xem thông tin định danh đầy đủ của bệnh nhân này.", HttpStatus.FORBIDDEN),
    PII_VALUE_NOT_SET("PAT_007", "Bệnh nhân chưa có giá trị cho thông tin này", HttpStatus.NOT_FOUND),
    PII_DECRYPTION_FAILED("PAT_008",
            "Không thể hiển thị thông tin lúc này. Vui lòng thử lại sau hoặc liên hệ Quản trị viên.",
            HttpStatus.INTERNAL_SERVER_ERROR),
    HEALTH_RECORD_ACCESS_FORBIDDEN("PAT_013",
            "Bạn không có quyền xem hồ sơ sức khỏe ngoài tài khoản đã đăng ký.", HttpStatus.FORBIDDEN),
    PATIENT_ACCOUNT_NOT_LINKED("PAT_014",
            "Tài khoản chưa được liên kết với hồ sơ bệnh nhân. Vui lòng liên hệ bệnh viện.", HttpStatus.NOT_FOUND),
    PORTAL_ENCOUNTER_NOT_FOUND("PAT_015",
            "Không tìm thấy lượt khám đã hoàn tất này trong hồ sơ của bạn.", HttpStatus.NOT_FOUND),
    PORTAL_RESULT_NOT_FOUND("PAT_016",
            "Không tìm thấy kết quả cận lâm sàng này trong hồ sơ của bạn.", HttpStatus.NOT_FOUND),
    HEALTH_RECORD_ALREADY_LOCKED("PAT_017",
            "Hồ sơ sức khỏe của bệnh nhân đã bị khóa trước đó.", HttpStatus.CONFLICT),
    HEALTH_RECORD_NOT_FOUND("PAT_018",
            "Không tìm thấy hồ sơ sức khỏe của bệnh nhân.", HttpStatus.NOT_FOUND);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    PatientErrorCode(String code, String message, HttpStatus httpStatus) {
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
