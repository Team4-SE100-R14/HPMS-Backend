package com.hpms.enums;

/**
 * Status of a bed as stored in {@code bed.bed_status}. The board shows three: free, in use and under maintenance;
 * a bed waiting for disinfection is shown as under maintenance, since nobody can be placed in it.
 */
public enum BedStatus {
    AVAILABLE,
    OCCUPIED,
    MAINTENANCE,
    PENDING_DISINFECTION;

    /** The status as the board shows it: one of {@code AVAILABLE}, {@code OCCUPIED} or {@code MAINTENANCE}. */
    public BedStatus onBoard() {
        return this == PENDING_DISINFECTION ? MAINTENANCE : this;
    }
}
