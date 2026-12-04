package com.hpms.service.monitoring;

import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;

/**
 * The cooldown policy (REQ-REC-04). Per inpatient and parameter, an alert is not repeated within the window at the
 * same level; a Red is never held back by an earlier Yellow (the patient got worse), but a Yellow is held back after
 * a Red (the patient is better than what was already reported); a return to normal starts over.
 */
public interface AlertSuppression {

    /** True when the parameter may raise an alert now; its cooldown then runs. False when it is suppressed. */
    boolean admit(String inpatientId, VitalParameter parameter, VitalLevel level);

    /** Gives the cooldown back: the alert it was taken for was not stored. */
    void release(String inpatientId, VitalParameter parameter, VitalLevel level);

    /** The parameter is normal again: whatever was reported before may be reported again. */
    void reset(String inpatientId, VitalParameter parameter);
}
