package com.hpms.enums;

import com.hpms.constant.EncounterConstants;

/**
 * Binary classification made at the reception desk (UC-ADM-03). It only routes the patient into a queue; it does
 * not feed the vital-sign alert rules. The enum name is the value stored in {@code clinical_encounter.acuity_category}.
 */
public enum AcuityCategory {

    /** Life-threatening: priority 1, queue of the emergency department. */
    EMERGENCY(EncounterConstants.PRIORITY_EMERGENCY, EncounterConstants.DEPARTMENT_EMERGENCY),
    /** Everything else: priority 2, queue of the outpatient department. */
    NON_EMERGENCY(EncounterConstants.PRIORITY_NON_EMERGENCY, EncounterConstants.DEPARTMENT_OUTPATIENT);

    private final int priorityLevel;
    private final String departmentCode;

    AcuityCategory(int priorityLevel, String departmentCode) {
        this.priorityLevel = priorityLevel;
        this.departmentCode = departmentCode;
    }

    public int priorityLevel() {
        return priorityLevel;
    }

    /** Code of the department whose queue a visit of this category joins. */
    public String departmentCode() {
        return departmentCode;
    }

    /** @return {@code true} when {@code value} is exactly the name of this category */
    public boolean is(String value) {
        return name().equals(value);
    }
}
