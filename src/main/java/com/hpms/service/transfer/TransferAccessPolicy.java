package com.hpms.service.transfer;

import com.hpms.entity.auth.Department;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.exception.AppException;
import com.hpms.exception.BaseErrorCode;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import org.springframework.stereotype.Component;

/** Who may handle the transfer forms of a visit: its doctor only. */
@Component
public class TransferAccessPolicy {

    private final EncounterAccessPolicy encounterPolicy;

    public TransferAccessPolicy(EncounterAccessPolicy encounterPolicy) {
        this.encounterPolicy = encounterPolicy;
    }

    /**
     * Refuses anyone but the doctor of the visit. A caller of another department gets {@code notFoundError}, so that
     * the visit is not told apart from one that does not exist.
     *
     * @return the staff code of the caller
     */
    public String requireDoctorOfEncounter(Caller caller, ClinicalEncounter encounter, BaseErrorCode notFoundError) {
        String staffId = encounterPolicy.staffIdOf(caller.userId()).orElse(null);
        if (encounterPolicy.isDoctorOfEncounter(staffId, encounter)) {
            return staffId;
        }
        throw new AppException(worksInDepartment(caller, encounter.getDepartment())
                ? ClinicalErrorCode.DOCTOR_NOT_ASSIGNED : notFoundError);
    }

    private static boolean worksInDepartment(Caller caller, Department department) {
        return department != null && caller.departmentCodes() != null
                && caller.departmentCodes().contains(department.getDepartmentCode());
    }
}
