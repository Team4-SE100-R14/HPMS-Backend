package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Inpatient admission error codes. A refusal about who the doctor is or the state of the visit reuses the clinical
 * codes ({@code CLI_004}, {@code CLI_006}, ...), so that it reads the same on every screen of a visit.
 */
public enum InpatientErrorCode implements BaseErrorCode {

    ACTIVE_ADMISSION_EXISTS("INP_001",
            "Bệnh nhân đã có bệnh án nội trú đang hoạt động. Không được nhập viện đồng thời nhiều bệnh án.",
            HttpStatus.CONFLICT),
    TREATMENT_DEPARTMENT_INVALID("INP_002",
            "Khoa điều trị không tồn tại, đã ngừng hoạt động hoặc không nhận bệnh nhân nội trú.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    ATTENDING_DOCTOR_INVALID("INP_003",
            "Bác sĩ phụ trách phải là bác sĩ đang hoạt động và thuộc khoa điều trị đã chọn.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    ADMISSION_KEY_REUSED("INP_004",
            "Khóa chống gửi trùng này đã được dùng cho một yêu cầu nhập viện khác.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    HEALTH_RECORD_LOCKED("INP_005",
            "Hồ sơ sức khỏe của bệnh nhân đã bị khóa nên chưa thể lập bệnh án nội trú.",
            HttpStatus.CONFLICT);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    InpatientErrorCode(String code, String message, HttpStatus httpStatus) {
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
