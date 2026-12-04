package com.hpms.enums;

/**
 * Lifecycle status of an electronic prescription.
 * Stored in {@code prescription.status} and validated by {@code chk_prescription_status}.
 */
public enum PrescriptionStatus {

    /** Draft prescription being authored; lines can be added, updated or removed. */
    DRAFT,

    /** Final signed prescription; immutable by database trigger, can only be superseded by a replacement. */
    LOCKED,

    /** Cancelled prescription; retained for historical audit trail. */
    CANCELLED;

    public boolean isDraft() {
        return this == DRAFT;
    }

    public boolean isLocked() {
        return this == LOCKED;
    }

    public boolean isCancelled() {
        return this == CANCELLED;
    }

    public static PrescriptionStatus from(String raw) {
        if (raw == null || raw.isBlank()) {
            return DRAFT;
        }
        for (PrescriptionStatus status : values()) {
            if (status.name().equalsIgnoreCase(raw.trim())) {
                return status;
            }
        }
        return DRAFT;
    }
}
