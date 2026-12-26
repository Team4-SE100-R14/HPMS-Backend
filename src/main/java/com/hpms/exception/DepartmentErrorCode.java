package com.hpms.exception;

import org.springframework.http.HttpStatus;

/**
 * Error codes for department configuration and admin bed inventory management.
 */
public enum DepartmentErrorCode implements BaseErrorCode {

    DEPARTMENT_NOT_FOUND("DEP_001",
            "Không tìm thấy khoa/phòng.",
            HttpStatus.NOT_FOUND),
    DEPARTMENT_CODE_EXISTS("DEP_002",
            "Mã khoa/phòng đã tồn tại trong hệ thống.",
            HttpStatus.CONFLICT),
    DEPARTMENT_TYPE_INVALID("DEP_003",
            "Loại khoa/phòng không hợp lệ. Các giá trị hợp lệ: EMERGENCY, OUTPATIENT, INPATIENT, PARACLINICAL, ADMINISTRATIVE, OTHER.",
            HttpStatus.BAD_REQUEST),
    DEPARTMENT_DELETE_HAS_DEPENDENCIES("DEP_004",
            "Không thể xóa khoa/phòng vì vẫn còn dữ liệu liên quan (nhân viên, giường bệnh, bệnh án, lượt khám hoặc cảnh báo). Vui lòng chuyển sang trạng thái ngừng hoạt động.",
            HttpStatus.CONFLICT),
    DEPARTMENT_DEACTIVATE_HAS_ACTIVE_OPERATIONS("DEP_005",
            "Không thể ngừng hoạt động khoa/phòng khi vẫn còn bệnh nhân nội trú đang điều trị, giường đang sử dụng hoặc bệnh nhân đang chờ khám.",
            HttpStatus.CONFLICT),
    DEPARTMENT_DISABLE_BEDS_HAS_EXISTING_BEDS("DEP_006",
            "Không thể tắt cấu hình giường bệnh vì khoa vẫn còn giường bệnh tồn tại hoặc bệnh án nội trú đang hoạt động.",
            HttpStatus.CONFLICT),
    BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS("DEP_007",
            "Khoa/phòng này không được cấu hình cho phép quản lý giường bệnh.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    BED_DEPARTMENT_INACTIVE("DEP_008",
            "Không thể thêm giường bệnh vào khoa/phòng đã ngừng hoạt động.",
            HttpStatus.UNPROCESSABLE_ENTITY),
    BED_ID_EXISTS("DEP_009",
            "Mã giường bệnh đã tồn tại trong hệ thống.",
            HttpStatus.CONFLICT),
    BED_IMPORT_FILE_EMPTY("DEP_010",
            "Tệp nhập giường bệnh không được để trống.",
            HttpStatus.BAD_REQUEST),
    BED_IMPORT_FILE_INVALID("DEP_011",
            "Tệp tải lên không hợp lệ. Vui lòng sử dụng tệp Excel (.xlsx) hoặc CSV theo đúng mẫu.",
            HttpStatus.BAD_REQUEST),
    BED_IMPORT_TOO_LARGE("DEP_012",
            "Tệp nhập giường bệnh vượt quá giới hạn cho phép (tối đa 2 MB và 500 dòng dữ liệu).",
            HttpStatus.BAD_REQUEST);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    DepartmentErrorCode(String code, String message, HttpStatus httpStatus) {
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
