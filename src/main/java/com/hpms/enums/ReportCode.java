package com.hpms.enums;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * The reports that can be exported, by use case code, with who may export each. Only an administrator or a doctor
 * exports, and never a report they may not run: 01A and 01B are the administrator's, 03 the doctor's.
 */
public enum ReportCode {
    PATIENT_VOLUME("UC-REPORT-01A", "Thống kê tiếp nhận và số lượng bệnh nhân", Role.ADMIN),
    BED_CAPACITY("UC-REPORT-01B", "Thống kê công suất và sử dụng giường bệnh", Role.ADMIN),
    ICD_FREQUENCY("UC-REPORT-02", "Thống kê tần suất bệnh theo mã ICD-10", Role.ADMIN, Role.DOCTOR),
    VITAL_TRENDS("UC-REPORT-03", "Thống kê diễn tiến dấu hiệu sinh tồn", Role.DOCTOR),
    MEDICATION_SAFETY("UC-REPORT-04", "Thống kê an toàn thuốc và ghi đè cảnh báo lâm sàng", Role.ADMIN, Role.DOCTOR),
    AUDIT_LOGS("UC-REPORT-05", "Nhật ký kiểm toán và truy vết hoạt động người dùng", Role.ADMIN, Role.DOCTOR);

    private final String code;
    private final String title;
    private final Set<Role> exporters;

    ReportCode(String code, String title, Role... exporters) {
        this.code = code;
        this.title = title;
        this.exporters = Set.of(exporters);
    }

    public String code() {
        return code;
    }

    public String title() {
        return title;
    }

    public boolean mayBeExportedBy(String role) {
        return exporters.stream().anyMatch(r -> r.is(role));
    }

    public static Optional<ReportCode> of(String code) {
        return Arrays.stream(values()).filter(r -> r.code.equals(code)).findFirst();
    }
}
