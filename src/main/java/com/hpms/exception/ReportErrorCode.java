package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Errors of the reports and statistics module (UC-REPORT-*).
 */
public enum ReportErrorCode implements BaseErrorCode {

    START_AFTER_END("RPT_001", "Start date cannot exceed end date.", HttpStatus.BAD_REQUEST),
    END_IN_FUTURE("RPT_002", "End date cannot be later than today.", HttpStatus.BAD_REQUEST),
    DEPARTMENT_INVALID("RPT_003",
            "Khoa không tồn tại hoặc không phải khoa điều trị nội trú. Vui lòng chọn lại khoa hoặc chọn ALL.",
            HttpStatus.BAD_REQUEST),
    INVALID_FILTER("RPT_004", "Tiêu chí thống kê không hợp lệ", HttpStatus.BAD_REQUEST),
    INVALID_PATIENT_CODE("RPT_005", "Mã bệnh nhân không đúng định dạng BN-YY-xxxx", HttpStatus.BAD_REQUEST),
    HEALTH_RECORD_NOT_FOUND("RPT_006", "Không tìm thấy hồ sơ sức khỏe của bệnh nhân này", HttpStatus.NOT_FOUND),
    NO_VITAL_DATA("RPT_007", "Bệnh nhân chưa có dữ liệu dấu hiệu sinh tồn để phân tích", HttpStatus.NOT_FOUND),
    PATIENT_ACCESS_DENIED("RPT_008", "Bạn chưa từng khám hoặc điều trị bệnh nhân này nên không được xem diễn tiến sinh hiệu",
            HttpStatus.FORBIDDEN),
    AUDIT_SCOPE_FORBIDDEN("RPT_009",
            "Bạn không có quyền tra cứu nhật ký ngoài phạm vi khoa/phòng được cấp", HttpStatus.FORBIDDEN),
    AUDIT_LOG_NOT_FOUND("RPT_010", "Không tìm thấy bản ghi nhật ký này", HttpStatus.NOT_FOUND),
    EXPORT_FORBIDDEN("RPT_011", "Bạn không có quyền xuất báo cáo này", HttpStatus.FORBIDDEN),
    REPORT_UNKNOWN("RPT_012", "Không có báo cáo với mã này", HttpStatus.NOT_FOUND),
    EXPORT_FAILED("RPT_013", "Xuất báo cáo thất bại. Vui lòng thử lại sau.", HttpStatus.INTERNAL_SERVER_ERROR),
    INVALID_REPORT_MONTH("RPT_014", "Tháng đánh giá không hợp lệ. Dùng định dạng YYYY-MM.", HttpStatus.BAD_REQUEST),
    AI_REPORT_COOLDOWN("RPT_015",
            "Monthly AI reporting workflow was triggered recently. Please wait before re-triggering.",
            HttpStatus.TOO_MANY_REQUESTS),
    EXTRACT_UNAUTHORIZED("RPT_016",
            "Analytics extraction token missing or rejected.",
            HttpStatus.UNAUTHORIZED),
    AI_REPORT_CONFIG_INVALID("RPT_017",
            "AI report options are invalid. Months must be 1-12 and top diseases must be 1-15.",
            HttpStatus.BAD_REQUEST),
    AI_RECIPIENT_INVALID("RPT_018",
            "Invalid AI report recipient destination for the chosen channel.",
            HttpStatus.BAD_REQUEST),
    AI_RECIPIENT_DUPLICATE("RPT_019",
            "This recipient is already configured for that channel.",
            HttpStatus.CONFLICT),
    AI_RECIPIENT_NOT_FOUND("RPT_020",
            "AI report recipient not found.",
            HttpStatus.NOT_FOUND),
    AI_REPORT_CALLBACK_UNAUTHORIZED("RPT_021",
            "AI report callback token missing or rejected.",
            HttpStatus.UNAUTHORIZED),
    AI_REPORT_CALLBACK_INVALID("RPT_022",
            "AI report callback payload is invalid.",
            HttpStatus.BAD_REQUEST),
    AI_REPORT_DOWNLOAD_UNAVAILABLE("RPT_023",
            "The verified report is not downloadable yet (no S3 key or storage is not configured).",
            HttpStatus.CONFLICT);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    ReportErrorCode(String code, String message, HttpStatus httpStatus) {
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
