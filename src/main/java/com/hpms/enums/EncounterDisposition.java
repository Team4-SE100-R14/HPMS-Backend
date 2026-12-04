package com.hpms.enums;

/**
 * How an outpatient encounter ended (KetLuanDieuTri). The enum name is the value stored in
 * {@code clinical_encounter.disposition}.
 */
public enum EncounterDisposition {
    /** ChoVeKeDon: examined and sent home with a prescription. */
    OUTPATIENT_COMPLETED,
    /** ChiDinhNhapVien: the patient is to be admitted. */
    INPATIENT_ADMISSION,
    /** ChuyenVien: the patient is referred to another hospital. */
    TRANSFER_OUT
}
