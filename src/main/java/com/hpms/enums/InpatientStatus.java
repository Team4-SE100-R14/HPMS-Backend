package com.hpms.enums;

/**
 * Lifecycle of an inpatient record ({@code inpatient_record.status}). The SRS names the states KhoiTao, DangDieuTri
 * and DaXuatVien; the database stores these English names.
 */
public enum InpatientStatus {
    /** KhoiTao: opened, no bed yet. */
    INITIALIZED,
    /** DangDieuTri: admitted to a bed; vital signs may be charted. */
    UNDER_TREATMENT,
    /** DaXuatVien: discharged, the record is read-only. */
    DISCHARGED;

    public boolean is(String value) {
        return name().equals(value);
    }
}
