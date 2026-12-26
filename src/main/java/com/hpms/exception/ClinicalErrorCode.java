package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Clinical encounter error codes (sign-off, lock, addenda).
 */
public enum ClinicalErrorCode implements BaseErrorCode {

    ENCOUNTER_NOT_FOUND("CLI_001", "Không tìm thấy lượt khám", HttpStatus.NOT_FOUND),
    ENCOUNTER_ALREADY_FINALIZED("CLI_002", "Lượt khám đã hoàn tất và bị khóa", HttpStatus.FORBIDDEN),
    INVALID_ICD10_CODE("CLI_003", "Chẩn đoán phải được chọn từ danh mục ICD-10 chuẩn", HttpStatus.BAD_REQUEST),
    DOCTOR_NOT_ASSIGNED("CLI_004",
            "Bác sĩ không được phân công cho lượt khám này", HttpStatus.FORBIDDEN),
    DIAGNOSIS_REQUIRED("CLI_005",
            "Từ chối ký duyệt: Yêu cầu bắt buộc phải có Chẩn đoán ICD-10 và Kết luận điều trị",
            HttpStatus.UNPROCESSABLE_ENTITY),
    ENCOUNTER_NOT_IN_PROGRESS("CLI_006",
            "Chỉ thực hiện được khi lượt khám đang ở trạng thái Đang khám", HttpStatus.CONFLICT),
    SYMPTOMS_REQUIRED("CLI_007",
            "Từ chối ký duyệt: Cần mô tả triệu chứng lâm sàng trước khi ký duyệt",
            HttpStatus.UNPROCESSABLE_ENTITY),
    PARACLINICAL_NOT_COMPLETED("CLI_008",
            "Không thể hoàn tất khám khi chỉ định cận lâm sàng chưa có kết quả", HttpStatus.CONFLICT),
    PRESCRIPTION_DRAFT_PENDING("CLI_009",
            "Không thể hoàn tất khám khi còn đơn thuốc đang soạn. Vui lòng khóa hoặc hủy đơn nháp trước khi ký duyệt.",
            HttpStatus.CONFLICT),
    ENCOUNTER_NOT_LOCKED("CLI_010",
            "Chỉ bổ sung phụ lục cho lượt khám đã hoàn tất và bị khóa", HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_INVALID("CLI_011",
            "Thiếu hoặc sai định dạng khóa chống gửi trùng (Idempotency-Key, 16 đến 64 ký tự chữ, số, gạch ngang hoặc gạch dưới)",
            HttpStatus.BAD_REQUEST),
    IDEMPOTENCY_KEY_REUSED("CLI_012",
            "Khóa chống gửi trùng này đã được dùng cho một phụ lục có nội dung khác", HttpStatus.UNPROCESSABLE_ENTITY),
    ENCOUNTER_STALE_DIAGNOSIS("CLI_013",
            "Chẩn đoán xác định đã được thay đổi ở phiên khác. Vui lòng tải lại phiếu khám trước khi ký duyệt.",
            HttpStatus.CONFLICT);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    ClinicalErrorCode(String code, String message, HttpStatus httpStatus) {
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
