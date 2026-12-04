package com.hpms.service.monitoring;

import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;

import java.time.Duration;

/**
 * Remembers, per inpatient, parameter and level, that an alert was just sent (UC-REC-05.4.a). Implementations throw a
 * {@link RuntimeException} when the store cannot be reached, so the caller can fall back to the alerts in the database.
 */
public interface AlertCooldownStore {

    /** Starts the cooldown; false when one is already running. Atomic, so two nodes cannot both win. */
    boolean acquire(String inpatientId, VitalParameter parameter, VitalLevel level, Duration window);

    boolean isActive(String inpatientId, VitalParameter parameter, VitalLevel level);

    /** Ends one cooldown, for an alert that could not be saved after all. */
    void release(String inpatientId, VitalParameter parameter, VitalLevel level);

    /** Ends every cooldown of the parameter: it has been normal again (UC-REC-05.4.c). */
    void clear(String inpatientId, VitalParameter parameter);
}
