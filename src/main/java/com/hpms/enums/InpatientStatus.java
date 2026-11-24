package com.hpms.enums;

/**
 * Progress of an inpatient admission. The enum name is the value stored in {@code inpatient_record.status}.
 *
 * <pre>INITIALIZED (KhoiTao) -> UNDER_TREATMENT (DangDieuTri) -> DISCHARGED (DaXuatVien)</pre>
 */
public enum InpatientStatus {
    INITIALIZED,
    UNDER_TREATMENT,
    DISCHARGED;

    /** @return {@code true} when {@code value} is exactly the name of this status */
    public boolean is(String value) {
        return name().equals(value);
    }
}
