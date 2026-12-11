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
            HttpStatus.CONFLICT),
    INPATIENT_RECORD_NOT_FOUND("INP_006",
            "Không tìm thấy bệnh án nội trú.",
            HttpStatus.NOT_FOUND),
    INPATIENT_NOT_UNDER_TREATMENT("INP_007",
            "Bệnh án nội trú không ở trạng thái đang điều trị nên không thể thực hiện thao tác này.",
            HttpStatus.CONFLICT),
    NOT_ATTENDING_DOCTOR("INP_008",
            "Chỉ bác sĩ phụ trách của bệnh án mới được ghi nhận diễn biến điều trị hoặc hoàn tất xuất viện.",
            HttpStatus.FORBIDDEN),
    PROGRESS_NOTE_KEY_REUSED("INP_009",
            "Khóa chống gửi trùng này đã được dùng cho một diễn biến điều trị khác.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    BED_NOT_FOUND("INP_010",
            "Không tìm thấy giường bệnh.",
            HttpStatus.NOT_FOUND),
    BED_DEPARTMENT_FORBIDDEN("INP_011",
            "Bạn không có quyền xem giường của khoa này.",
            HttpStatus.FORBIDDEN),
    BED_NOT_AVAILABLE("INP_012",
            "Giường vừa được người khác nhận hoặc không còn trống. Vui lòng chọn giường khác.",
            HttpStatus.CONFLICT),
    INPATIENT_NOT_WAITING_FOR_BED("INP_013",
            "Bệnh án nội trú không còn ở trạng thái chờ giường hoặc đã được xếp giường.",
            HttpStatus.CONFLICT),
    BED_OUTSIDE_TREATMENT_DEPARTMENT("INP_014",
            "Giường không thuộc khoa điều trị của bệnh án.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    SOURCE_BED_NOT_LINKED("INP_015",
            "Giường hiện tại không còn gắn với bệnh nhân. Vui lòng tải lại dữ liệu.",
            HttpStatus.CONFLICT),
    BED_NOT_IN_MAINTENANCE("INP_016",
            "Giường không ở trạng thái bảo trì hoặc vẫn còn bệnh nhân nên không thể xác nhận sẵn sàng.",
            HttpStatus.CONFLICT),
    TRANSFER_TO_SAME_BED("INP_017",
            "Giường đích phải khác giường hiện tại của bệnh nhân.",
            HttpStatus.UNPROCESSABLE_ENTITY);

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
