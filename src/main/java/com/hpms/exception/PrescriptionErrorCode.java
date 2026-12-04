package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Electronic prescription error codes (UC-PRES-04.1 to 04.7). A refusal that is about who the doctor is or what state
 * the visit is in uses the clinical codes ({@code CLI_004}, {@code CLI_006}, {@code CLI_002}) so that it reads the same
 * on every screen of a visit.
 */
public enum PrescriptionErrorCode implements BaseErrorCode {

    PRESCRIPTION_NOT_FOUND("RX_001", "Không tìm thấy đơn thuốc", HttpStatus.NOT_FOUND),
    DRUG_ALLERGY_CONTRAINDICATION("RX_002", "Phát hiện chống chỉ định do dị ứng thuốc của bệnh nhân",
            HttpStatus.UNPROCESSABLE_ENTITY),
    DRUG_INTERACTION_CONFLICT("RX_003", "Phát hiện tương tác thuốc nguy hiểm", HttpStatus.UNPROCESSABLE_ENTITY),
    ENCOUNTER_ALREADY_HAS_PRESCRIPTION("RX_006",
            "Lượt khám này đã có đơn thuốc. Mỗi lượt khám chỉ có một đơn thuốc hiệu lực.", HttpStatus.CONFLICT),
    PRESCRIPTION_LOCKED("RX_007",
            "Đơn thuốc đã khóa nên không thể sửa hoặc hủy. Nếu cần thay đổi, hãy tạo đơn thay thế.",
            HttpStatus.FORBIDDEN),
    PRESCRIPTION_NOT_DRAFT("RX_008", "Đơn thuốc này không còn ở trạng thái đang soạn.", HttpStatus.CONFLICT),
    EMPTY_PRESCRIPTION("RX_009", "Cần thêm ít nhất một dòng thuốc trước khi lưu đơn nháp.", HttpStatus.BAD_REQUEST),
    MEDICATION_UNAVAILABLE("RX_010",
            "Thuốc đã chọn hiện không có trong danh mục thuốc của bệnh viện.", HttpStatus.BAD_REQUEST),
    LINE_NOT_IN_PRESCRIPTION("RX_011", "Dòng thuốc không thuộc đơn thuốc này.", HttpStatus.BAD_REQUEST),
    SAFETY_CHECK_NOT_FOUND("RX_012", "Chưa có kết quả kiểm tra an toàn cho đơn thuốc này.", HttpStatus.NOT_FOUND),
    JUSTIFICATION_REQUIRED("RX_013",
            "Đơn thuốc có cảnh báo lâm sàng. Vui lòng nhập lý do chuyên môn (tối thiểu 5 ký tự) để tiếp tục.",
            HttpStatus.BAD_REQUEST),
    PRESCRIPTION_NOT_LOCKED("RX_014", "Chỉ có thể tạo đơn thay thế cho đơn thuốc đã khóa.", HttpStatus.CONFLICT),
    REPLACEMENT_ALREADY_EXISTS("RX_015", "Đơn thuốc này đã có đơn thay thế đang hiệu lực.", HttpStatus.CONFLICT),
    /**
     * The draft was saved again while its safety check was running, so the result describes lines that no longer
     * exist; it is discarded and the doctor runs the check again.
     */
    SAFETY_CHECK_OUTDATED("RX_016",
            "Đơn thuốc vừa được chỉnh sửa trong lúc kiểm tra an toàn. Vui lòng chạy lại kiểm tra an toàn.",
            HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_REUSED("RX_017",
            "Khóa chống gửi trùng (Idempotency-Key) này đã được dùng cho một yêu cầu đơn thuốc khác.",
            HttpStatus.UNPROCESSABLE_ENTITY);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    PrescriptionErrorCode(String code, String message, HttpStatus httpStatus) {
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
