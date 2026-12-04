package com.hpms.dto.response.prescription;

/**
 * What the prescribing screen of a visit opens with (UC-PRES-04.1.a): the draft being written, if one was saved,
 * and the prescription in force, which is a locked one that no later locked prescription replaced. Both are {@code null}
 * when nothing was saved yet, and the screen then starts an empty draft that is not stored until its first save.
 *
 * <p>A replacement being written beside the locked prescription it replaces gives both.
 *
 * @param encounterId the encounter identifier
 * @param canPrescribe whether the doctor can add, change, cancel or lock a prescription now, decided by the server:
 *                     {@code true} only while the visit is in progress and not locked
 * @param draft the draft prescription if one exists, otherwise {@code null}
 * @param effective the locked prescription in force if one exists, otherwise {@code null}
 */
public record PrescriptionWorkspaceResponse(
        String encounterId,
        boolean canPrescribe,
        PrescriptionResponse draft,
        PrescriptionResponse effective
) {
}
