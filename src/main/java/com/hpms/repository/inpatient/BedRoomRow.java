package com.hpms.repository.inpatient;

/** A room that has at least one bed, with the department it belongs to. */
public record BedRoomRow(String departmentCode, String roomNumber) {
}
