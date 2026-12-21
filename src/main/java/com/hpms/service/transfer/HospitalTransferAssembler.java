package com.hpms.service.transfer;

import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.request.transfer.SignTransferRequest.DestinationContact;
import com.hpms.dto.request.transfer.SignTransferRequest.Escort;
import com.hpms.dto.response.transfer.HospitalTransferResponse;
import com.hpms.dto.response.transfer.TransferClinicalSummary;
import com.hpms.dto.response.transfer.TransferPatientResponse;
import com.hpms.dto.response.transfer.TransferSummaryResponse;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.transfer.HospitalTransfer;
import com.hpms.enums.EscortTitle;
import com.hpms.enums.HospitalTransferStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.security.pii.PiiProtector;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Turns a transfer form into the answers of the API. Runs inside the transaction of the caller. */
@Component
public class HospitalTransferAssembler {

    private final PiiProtector protector;
    private final ObjectMapper objectMapper;
    private final PrescriptionRepository prescriptionRepository;

    public HospitalTransferAssembler(PiiProtector protector, ObjectMapper objectMapper,
                                     PrescriptionRepository prescriptionRepository) {
        this.protector = protector;
        this.objectMapper = objectMapper;
        this.prescriptionRepository = prescriptionRepository;
    }

    /** The form without the identity of the patient or any clinical text. */
    public static TransferSummaryResponse toSummary(HospitalTransfer transfer) {
        return new TransferSummaryResponse(transfer.getTransferId(), transfer.getEncounterId(), transfer.getStatus(),
                transfer.getDestinationName(), transfer.getUrgency(), transfer.getReason(), transfer.getSignedAt(),
                transfer.getValidUntil(), transfer.getCancelReason(), transfer.getCancelledAt(),
                transfer.getDepartedAt());
    }

    /** The whole form. It reveals the insurance number, so the caller must record the reading. */
    public HospitalTransferResponse toDetail(HospitalTransfer transfer) {
        return new HospitalTransferResponse(
                toSummary(transfer),
                toPatient(transfer.getPatient()),
                objectMapper.readValue(transfer.getClinicalSummary(), TransferClinicalSummary.class),
                transfer.getDestinationAddress(),
                transfer.getDestinationContactName() == null ? null : new DestinationContact(
                        transfer.getDestinationContactName(), transfer.getDestinationContactPhone()),
                transfer.getConsultationOpinion(),
                transfer.getRequestedBy(),
                transfer.isInsuranceNoticeConfirmed(),
                transfer.getConditionAtTransfer(),
                transfer.getTreatmentPlan(),
                transfer.getProceduresPerformed(),
                transfer.getTransportMeans(),
                transfer.getEscortName() == null ? null : new Escort(transfer.getEscortName(),
                        EscortTitle.valueOf(transfer.getEscortTitle()), transfer.getEscortQualification()),
                transfer.getExplainedTo(),
                transfer.getInsuranceValidity(),
                transfer.getSignedBy().getFullName(),
                transfer.getDepartureConfirmedBy() == null ? null : transfer.getDepartureConfirmedBy().getFullName(),
                transfer.getFinalCondition(),
                isDraftPrescriptionPending(transfer));
    }

    /** The administrative part, read from the patient each time. It reveals the insurance number as well. */
    public TransferPatientResponse toPatient(Patient patient) {
        return new TransferPatientResponse(patient.getPatientId(), patient.getFullName(), patient.getDateOfBirth(),
                patient.getGender(), patient.getAddress(), revealInsuranceNumber(patient));
    }

    private boolean isDraftPrescriptionPending(HospitalTransfer transfer) {
        return HospitalTransferStatus.ISSUED.is(transfer.getStatus())
                && prescriptionRepository.existsByEncounterAndStatus(transfer.getEncounterId(),
                        ClinicalConstants.PRESCRIPTION_DRAFT);
    }

    private String revealInsuranceNumber(Patient patient) {
        String stored = patient.getHealthInsuranceNumber();
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return protector.reveal(stored);
        } catch (PiiDecryptionException unreadable) {
            throw new AppException(PatientErrorCode.PII_DECRYPTION_FAILED, unreadable);
        }
    }
}
