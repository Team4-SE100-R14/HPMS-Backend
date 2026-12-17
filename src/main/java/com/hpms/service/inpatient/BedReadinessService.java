package com.hpms.service.inpatient;

import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.service.encounter.Caller;

/** Puts a bed back in use once it has been cleaned or repaired, so that a patient can be given it again. */
public interface BedReadinessService {

    /**
     * Confirms that the bed is ready: from under maintenance (or waiting for disinfection) to free.
     *
     * @throws com.hpms.exception.AppException {@code INP_010} when the bed does not exist or belongs to a department
     *                                         the caller does not work in; {@code INP_016} when the bed is not under
     *                                         maintenance or someone still lies in it
     */
    BedDetailResponse markReady(Caller caller, String bedId);
}
