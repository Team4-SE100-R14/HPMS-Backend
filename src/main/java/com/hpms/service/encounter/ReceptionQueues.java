package com.hpms.service.encounter;

import com.hpms.constant.EncounterConstants;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The two queues of the reception and who may see which. One rule, used by the listing and by the real-time stream,
 * so a screen is never told about a queue its user could not read.
 */
public final class ReceptionQueues {

    /** The queues, in the order a receptionist sees them. */
    public static final List<String> RECEPTION_DEPARTMENT_CODES =
            List.of(EncounterConstants.DEPARTMENT_EMERGENCY, EncounterConstants.DEPARTMENT_OUTPATIENT);

    private ReceptionQueues() {
    }

    /**
     * A receptionist sees every reception queue; a nurse or a doctor only the ones their token names.
     *
     * @throws AppException {@code ENC_005} for any other role
     */
    public static Set<String> departmentCodesReadableBy(Caller caller) {
        if (Role.RECEPTIONIST.is(caller.role())) {
            return new LinkedHashSet<>(RECEPTION_DEPARTMENT_CODES);
        }
        if (Role.NURSE.is(caller.role()) || Role.DOCTOR.is(caller.role())) {
            Set<String> ownDepartmentCodes = new LinkedHashSet<>();
            for (String departmentCode : RECEPTION_DEPARTMENT_CODES) {
                if (caller.departmentCodes() != null && caller.departmentCodes().contains(departmentCode)) {
                    ownDepartmentCodes.add(departmentCode);
                }
            }
            return ownDepartmentCodes;
        }
        throw new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN);
    }
}
