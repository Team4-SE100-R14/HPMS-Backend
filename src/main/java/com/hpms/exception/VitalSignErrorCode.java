package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Errors of recording bedside vital signs (UC-REC-05.1.*). Codes VIT_003 and VIT_004 of ERROR_CODES.md are not used
 * by the bedside flow (no device pairing; the SpO2 range is a field validation).
 */
public enum VitalSignErrorCode implements BaseErrorCode {

    VITAL_SIGN_NOT_FOUND("VIT_001", "Không tìm thấy bản ghi sinh hiệu", HttpStatus.NOT_FOUND),
    PHYSIOLOGICAL_VALUE_OUT_OF_BOUNDS("VIT_002",
            "Value falls outside acceptable physiological limits.", HttpStatus.UNPROCESSABLE_ENTITY),
    BLOOD_PRESSURE_INVALID("VIT_005",
            "Huyết áp tâm thu phải lớn hơn huyết áp tâm trương", HttpStatus.UNPROCESSABLE_ENTITY),
    INPATIENT_NOT_FOUND("VIT_006", "Không tìm thấy hồ sơ nội trú", HttpStatus.NOT_FOUND),
    INPATIENT_NOT_UNDER_TREATMENT("VIT_007",
            "Chỉ ghi sinh hiệu cho bệnh án nội trú đang điều trị; hồ sơ đã xuất viện hoặc chưa tiếp nhận điều trị",
            HttpStatus.CONFLICT),
    MEASUREMENT_TIME_IN_FUTURE("VIT_008",
            "Thời điểm đo không được sau thời điểm hiện tại của hệ thống", HttpStatus.UNPROCESSABLE_ENTITY),
    VITAL_SIGN_ALREADY_VOIDED("VIT_010",
            "Phiếu sinh hiệu này đã được hủy trước đó", HttpStatus.CONFLICT),
    VITAL_SIGN_VOID_NOT_ALLOWED("VIT_011",
            "Chỉ được hủy phiếu sinh hiệu của bệnh án nội trú đang điều trị", HttpStatus.CONFLICT),
    NO_VITAL_VALUE("VIT_009",
            "Phiếu sinh hiệu phải có ít nhất một chỉ số đo được", HttpStatus.UNPROCESSABLE_ENTITY);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    VitalSignErrorCode(String code, String message, HttpStatus httpStatus) {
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
