package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Paraclinical order and result error codes (UC-CLS-01..03).
 */
public enum ParaclinicalErrorCode implements BaseErrorCode {

    ORDER_NOT_FOUND("CLS_001", "Lượt khám này chưa có phiếu chỉ định cận lâm sàng", HttpStatus.NOT_FOUND),
    ORDER_ALREADY_EXISTS("CLS_002",
            "Lượt khám đã có phiếu chỉ định cận lâm sàng, không thể tạo thêm phiếu thứ hai", HttpStatus.CONFLICT),
    ENCOUNTER_NOT_IN_PROGRESS("CLS_003",
            "Chỉ chỉ định cận lâm sàng được cho lượt khám đang ở trạng thái Đang khám", HttpStatus.CONFLICT),
    SERVICE_NOT_AVAILABLE("CLS_004",
            "Có dịch vụ cận lâm sàng không tồn tại hoặc đã ngừng sử dụng", HttpStatus.UNPROCESSABLE_ENTITY),
    DETAIL_NOT_FOUND("CLS_005", "Không tìm thấy dịch vụ cận lâm sàng", HttpStatus.NOT_FOUND),
    TECHNICIAN_ONLY("CLS_006", "Chỉ Kỹ thuật viên CLS mới có quyền tiếp nhận dịch vụ", HttpStatus.FORBIDDEN),
    DETAIL_NOT_PENDING("CLS_007",
            "Dịch vụ không còn ở trạng thái chờ thực hiện nên không thể tiếp nhận", HttpStatus.CONFLICT);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    ParaclinicalErrorCode(String code, String message, HttpStatus httpStatus) {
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
