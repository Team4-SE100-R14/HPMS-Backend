package com.hpms.enums;

/** Why a patient is transferred to another hospital; the name is stored in {@code hospital_transfer.reason}. */
public enum TransferReason {
    /** The condition fits another professional level, for example a stable patient going on with care near home. */
    PROFESSIONAL_LEVEL,
    /** This hospital cannot give the treatment the patient needs. */
    BEYOND_CAPABILITY,
    /** The patient or the legal representative asks for it. */
    PATIENT_REQUEST
}
