package com.hpms.dto.response.transfer;

/** What the system fills in before the doctor writes the rest of the form; nothing is stored yet. */
public record TransferDraftResponse(TransferPatientResponse patient, TransferClinicalSummary clinicalSummary) {
}
