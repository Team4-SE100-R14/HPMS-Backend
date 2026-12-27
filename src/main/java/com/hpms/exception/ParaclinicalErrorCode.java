package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Paraclinical order and result error codes (UC-CLS-01..03).
 */
public enum ParaclinicalErrorCode implements BaseErrorCode {

    ORDER_NOT_FOUND("CLS_001", "Không tìm thấy phiếu chỉ định cận lâm sàng của lượt khám này", HttpStatus.NOT_FOUND),
    OPEN_ORDER_EXISTS("CLS_002",
            "Lượt khám đang có phiếu chỉ định cận lâm sàng chưa xác nhận đã xem kết quả. "
                    + "Hãy chờ có kết quả và xác nhận đã xem trước khi chỉ định thêm", HttpStatus.CONFLICT),
    ENCOUNTER_NOT_IN_PROGRESS("CLS_003",
            "Chỉ chỉ định cận lâm sàng được cho lượt khám đang ở trạng thái Đang khám", HttpStatus.CONFLICT),
    SERVICE_NOT_AVAILABLE("CLS_004",
            "Có dịch vụ cận lâm sàng không tồn tại hoặc đã ngừng sử dụng", HttpStatus.UNPROCESSABLE_ENTITY),
    DETAIL_NOT_FOUND("CLS_005", "Không tìm thấy dịch vụ cận lâm sàng", HttpStatus.NOT_FOUND),
    TECHNICIAN_ONLY("CLS_006", "Chỉ Kỹ thuật viên CLS mới có quyền tiếp nhận dịch vụ", HttpStatus.FORBIDDEN),
    DETAIL_NOT_PENDING("CLS_007",
            "Dịch vụ không còn ở trạng thái chờ thực hiện nên không thể tiếp nhận", HttpStatus.CONFLICT),
    DETAIL_NOT_PROCESSING("CLS_008",
            "Chỉ nhập kết quả hoặc đính kèm tệp cho dịch vụ đang thực hiện", HttpStatus.CONFLICT),
    RESULT_REQUIRED("CLS_009",
            "Phải nhập ít nhất một kết quả định lượng hoặc kết luận mô tả trước khi lưu", HttpStatus.UNPROCESSABLE_ENTITY),
    DOCTOR_CANNOT_EDIT_RESULT("CLS_010",
            "Bác sĩ không được phép sửa kết quả do Kỹ thuật viên nhập", HttpStatus.FORBIDDEN),
    NOT_ASSIGNED_TECHNICIAN("CLS_011",
            "Dịch vụ này do kỹ thuật viên khác tiếp nhận", HttpStatus.FORBIDDEN),
    FILE_TYPE_NOT_SUPPORTED("CLS_012",
            "Định dạng tệp không được hỗ trợ. Chỉ nhận tệp PDF, JPEG, PNG và ảnh DICOM", HttpStatus.UNPROCESSABLE_ENTITY),
    FILE_TOO_LARGE("CLS_013", "Tệp vượt quá dung lượng tối đa cho phép", HttpStatus.UNPROCESSABLE_ENTITY),
    ORDER_FILES_TOO_LARGE("CLS_014",
            "Tổng dung lượng các tệp của phiếu vượt quá giới hạn cho phép", HttpStatus.UNPROCESSABLE_ENTITY),
    FILE_NOT_UPLOADED("CLS_015",
            "Không tìm thấy tệp đã tải lên. Vui lòng tải lại tệp", HttpStatus.UNPROCESSABLE_ENTITY),
    FILE_KEY_INVALID("CLS_016", "Mã tệp tải lên không hợp lệ", HttpStatus.BAD_REQUEST),
    FILE_CONTENT_MISMATCH("CLS_017",
            "Nội dung tệp không đúng với định dạng được khai báo", HttpStatus.UNPROCESSABLE_ENTITY),
    ATTACHMENT_NOT_FOUND("CLS_018", "Không tìm thấy tệp đính kèm", HttpStatus.NOT_FOUND),
    TOO_MANY_FILES("CLS_019", "Mỗi dịch vụ chỉ được đính kèm tối đa 20 tệp", HttpStatus.UNPROCESSABLE_ENTITY),
    FILE_ALREADY_ATTACHED("CLS_020", "Tệp này đã được đính kèm", HttpStatus.CONFLICT),
    RESULT_TECHNICIAN_ONLY("CLS_021",
            "Chỉ Kỹ thuật viên CLS mới được nhập kết quả và tải tệp lên", HttpStatus.FORBIDDEN),
    IDEMPOTENCY_KEY_REUSED("CLS_022",
            "Khóa Idempotency-Key này đã được dùng cho một yêu cầu chỉ định khác", HttpStatus.UNPROCESSABLE_ENTITY),
    ORDER_NOT_COMPLETED("CLS_023",
            "Phiếu chỉ định chưa có đủ kết quả nên chưa thể xác nhận đã xem kết quả", HttpStatus.CONFLICT),
    SERVICE_CODE_ALREADY_EXISTS("CLS_024",
            "Mã dịch vụ cận lâm sàng đã tồn tại", HttpStatus.CONFLICT),
    SERVICE_NOT_FOUND("CLS_025",
            "Không tìm thấy dịch vụ cận lâm sàng", HttpStatus.NOT_FOUND);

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
