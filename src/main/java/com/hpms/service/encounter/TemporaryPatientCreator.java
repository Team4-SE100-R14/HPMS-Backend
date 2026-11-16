package com.hpms.service.encounter;

import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;

/**
 * Creates the patient of a Code Red visit: a patient nobody has identified yet, with the one lifetime health record
 * every patient has. It joins the transaction of the caller, so a visit never exists without its patient.
 */
public interface TemporaryPatientCreator {

    /**
     * The patient is called {@code CODE RED - yy-nnnn} after the year and number of its code, so two years never
     * share a name. It carries placeholders in the columns that cannot be empty and has no citizen ID, insurance
     * number or searchable phone number. It is marked temporary until {@link Patient#completeIdentity()} is called.
     *
     * @return the health record, which holds the patient
     */
    HealthRecord create();
}
