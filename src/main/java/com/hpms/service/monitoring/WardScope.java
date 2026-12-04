package com.hpms.service.monitoring;

import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.InpatientRecord;

import java.util.Collection;

/**
 * Which ward an admitted patient belongs to, and whether a caller works in it. A patient lies in the ward of their bed,
 * or in the admitting ward until a bed is assigned. Every monitoring route that names a patient, a sheet or an alert
 * applies this, and answers "not found" outside the caller's wards so nothing is revealed about other wards.
 */
public final class WardScope {

    private WardScope() {
    }

    public static String codeOf(InpatientRecord record) {
        return record.getCurrentBed() != null
                ? record.getCurrentBed().getDepartment().getDepartmentCode()
                : record.getAdmittingDepartment().getDepartmentCode();
    }

    public static boolean isVisible(InpatientRecord record, Collection<String> wards) {
        return wards != null && wards.contains(codeOf(record));
    }

    public static BedLocation locationOf(InpatientRecord record) {
        Bed bed = record.getCurrentBed();
        return new BedLocation(codeOf(record), bed == null ? null : bed.getRoomNumber(),
                bed == null ? null : bed.getBedId());
    }
}
