package com.hpms.dto.response.transfer;

import com.hpms.dto.request.transfer.SignTransferRequest.DestinationContact;
import com.hpms.dto.request.transfer.SignTransferRequest.Escort;

/**
 * The whole transfer form, as it is printed and handed over.
 *
 * @param finalCondition           the condition at the last check before the departure; empty before that
 * @param draftPrescriptionPending whether the visit has a draft prescription, which the departure cancels
 */
public record HospitalTransferResponse(
        TransferSummaryResponse transfer,
        TransferPatientResponse patient,
        TransferClinicalSummary clinicalSummary,
        String destinationAddress,
        DestinationContact destinationContact,
        String consultationOpinion,
        String requestedBy,
        boolean insuranceNoticeConfirmed,
        String conditionAtTransfer,
        String treatmentPlan,
        String proceduresPerformed,
        String transport,
        Escort escort,
        String explainedTo,
        String insuranceValidity,
        String signedByName,
        String departureConfirmedByName,
        String finalCondition,
        boolean draftPrescriptionPending
) {
}
