package com.hpms.service.monitoring;

/** Where a patient lies: the ward that scopes the broadcast, and the room and bed when one is assigned. */
public record BedLocation(String departmentCode, String roomNumber, String bedId) {

    /** {@code room/bed} as kept on the alert, or null for a patient without a bed. */
    public String label() {
        return bedId == null ? null : roomNumber + "/" + bedId;
    }
}
