package com.hpms.exception;

import org.springframework.http.HttpStatus;

/** Errors of transferring a patient to another hospital. */
public enum TransferErrorCode implements BaseErrorCode {

    TRANSFER_NOT_FOUND("TRF_001", "Không tìm thấy phiếu chuyển viện.", HttpStatus.NOT_FOUND),
    ISSUED_TRANSFER_EXISTS("TRF_002", "Đã có phiếu chuyển viện đang hiệu lực.", HttpStatus.CONFLICT),
    TRANSFER_NOT_ISSUED("TRF_003",
            "Phiếu chuyển viện đã hủy hoặc bệnh nhân đã rời viện nên không thể thực hiện thao tác này.",
            HttpStatus.CONFLICT),
    ENCOUNTER_NOT_TRANSFERABLE("TRF_004",
            "Chỉ chuyển viện được cho lượt khám đang khám hoặc đang chờ kết quả cận lâm sàng.", HttpStatus.CONFLICT),
    TRANSFER_KEY_REUSED("TRF_005",
            "Khóa chống gửi trùng này đã được dùng cho một phiếu chuyển viện có nội dung khác.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    TRANSFER_FORM_REQUIRED("TRF_006",
            "Không thể ký hoàn tất với kết quả chuyển viện. Vui lòng lập phiếu chuyển viện và xác nhận rời viện.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    ISSUED_TRANSFER_PENDING("TRF_007",
            "Bệnh nhân còn phiếu chuyển viện đang hiệu lực. Vui lòng xác nhận rời viện hoặc hủy phiếu trước.",
            HttpStatus.CONFLICT),
    FINAL_CHECK_REQUIRED("TRF_008",
            "Chuyển viện cấp cứu phải có kết quả kiểm tra cuối và xác nhận phương tiện đủ thiết bị, thuốc cấp cứu.",
            HttpStatus.BAD_REQUEST),
    EXAMINATION_INCOMPLETE("TRF_009",
            "Phiếu khám phải có triệu chứng lâm sàng và chẩn đoán ICD-10 trước khi lập phiếu chuyển viện.",
            HttpStatus.BAD_REQUEST),
    INSURANCE_NOTICE_REQUIRED("TRF_010",
            "Phải xác nhận đã thông báo mức hưởng bảo hiểm y tế khi người bệnh tự yêu cầu chuyển viện.",
            HttpStatus.BAD_REQUEST);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    TransferErrorCode(String code, String message, HttpStatus httpStatus) {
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
