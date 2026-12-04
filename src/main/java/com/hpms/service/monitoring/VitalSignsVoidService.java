package com.hpms.service.monitoring;

import com.hpms.dto.request.monitoring.VoidVitalsRequest;
import com.hpms.dto.response.monitoring.VitalSignsResponse;

import java.util.Collection;

/**
 * Voiding a wrongly charted sheet. A sheet is never edited or deleted (REQ-REC-01): voiding marks it, with who and why,
 * and the nurse measures again with a new sheet.
 */
public interface VitalSignsVoidService {

    /**
     * Voids a sheet of a patient who is still under treatment, in a ward of the caller. A voided sheet is left out of
     * the history, of the latest values and of every later evaluation. Alerts it already raised are not withdrawn,
     * and a cooldown it started ends, so that measuring again can alert again. Fails with not found for a sheet
     * outside the caller's wards, and with a conflict for a sheet that is already voided.
     */
    VitalSignsResponse voidSheet(String vitalsId, VoidVitalsRequest request, String actorUserId,
                                 Collection<String> wards);
}
