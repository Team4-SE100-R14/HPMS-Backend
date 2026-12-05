package com.hpms.dto.response.inpatient;

import java.util.List;

/** What the bed board offers to narrow itself to: the departments of the caller, each with its rooms. */
public record BedFilterResponse(List<DepartmentRooms> departments) {

    /** One department of the caller and the rooms that have a bed, in room order; empty when it has no bed. */
    public record DepartmentRooms(String departmentCode, String departmentName, List<String> rooms) {
    }
}
