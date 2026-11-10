package com.hpms.service.impl;

import com.hpms.dto.response.UnmaskResponse;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.ClinicalEncounterRepository;
import com.hpms.repository.InpatientRecordRepository;
import com.hpms.repository.MedicalStaffRepository;
import com.hpms.repository.PatientRepository;
import com.hpms.service.PatientPiiService;
import com.hpms.service.security.pii.PiiAccessAuditor;
import com.hpms.service.security.pii.PiiAccessAuditor.FailureReason;
import com.hpms.service.security.pii.PiiField;
import com.hpms.service.security.pii.PiiProtector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientPiiServiceImpl implements PatientPiiService {

    private static final Logger log = LoggerFactory.getLogger(PatientPiiServiceImpl.class);

    static final String ROLE_RECEPTIONIST = "RECEPTIONIST";
    static final String ROLE_DOCTOR = "DOCTOR";
    /** Admission status in which the attending doctor may see the patient's identity data (DangDieuTri). */
    static final String INPATIENT_UNDER_TREATMENT = "UNDER_TREATMENT";

    private final PatientRepository patientRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final InpatientRecordRepository inpatientRepository;
    private final PiiProtector protector;
    private final PiiAccessAuditor auditor;

    public PatientPiiServiceImpl(PatientRepository patientRepository,
                                 MedicalStaffRepository medicalStaffRepository,
                                 ClinicalEncounterRepository encounterRepository,
                                 InpatientRecordRepository inpatientRepository,
                                 PiiProtector protector,
                                 PiiAccessAuditor auditor) {
        this.patientRepository = patientRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.encounterRepository = encounterRepository;
        this.inpatientRepository = inpatientRepository;
        this.protector = protector;
        this.auditor = auditor;
    }

    @Override
    @Transactional(readOnly = true)
    public UnmaskResponse unmask(String actorUserId, String actorRole, String patientId, PiiField attribute) {
        if (!attribute.isMasked()) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Thuộc tính này không thuộc phạm vi che dữ liệu nên không có thao tác xem đầy đủ");
        }

        // Authorization comes first, so someone who may not see anything learns nothing about which patients exist.
        if (!mayUnmask(actorUserId, actorRole, patientId)) {
            auditor.recordFailure(actorUserId, patientId, attribute, FailureReason.NOT_AUTHORIZED);
            log.warn("Unmask refused for user ID: {}, role: {}", actorUserId, actorRole);
            throw new AppException(PatientErrorCode.PII_UNMASK_FORBIDDEN);
        }

        Patient patient = patientRepository.findById(patientId).orElse(null);
        if (patient == null) {
            auditor.recordFailure(actorUserId, patientId, attribute, FailureReason.PATIENT_NOT_FOUND);
            throw new AppException(PatientErrorCode.PATIENT_NOT_FOUND);
        }

        String stored = storedValue(patient, attribute);
        if (stored == null || stored.isBlank()) {
            auditor.recordFailure(actorUserId, patientId, attribute, FailureReason.VALUE_NOT_SET);
            throw new AppException(PatientErrorCode.PII_VALUE_NOT_SET);
        }

        String plaintext;
        try {
            plaintext = protector.reveal(stored);
        } catch (PiiDecryptionException e) {
            auditor.recordFailure(actorUserId, patientId, attribute, FailureReason.DECRYPTION_FAILED);
            log.error("Stored {} of patient ID: {} could not be decrypted", attribute, patientId);
            throw new AppException(PatientErrorCode.PII_DECRYPTION_FAILED);
        }

        // Written before the value leaves the service: if the audit entry cannot be saved, nothing is revealed.
        auditor.recordSuccess(actorUserId, patientId, attribute);
        return UnmaskResponse.of(attribute, plaintext);
    }

    /**
     * Receptionists may always; a doctor only while treating this patient: examining doctor of an
     * encounter that is not yet locked, or attending doctor of an admission under treatment.
     */
    private boolean mayUnmask(String userId, String role, String patientId) {
        if (ROLE_RECEPTIONIST.equals(role)) {
            return true;
        }
        if (!ROLE_DOCTOR.equals(role)) {
            return false;
        }
        return medicalStaffRepository.findStaffIdByAccountId(userId)
                .map(staffId -> encounterRepository.existsOpenEncounter(patientId, staffId)
                        || inpatientRepository.existsByAttendingDoctorAndStatus(
                                patientId, staffId, INPATIENT_UNDER_TREATMENT))
                .orElse(false);
    }

    private static String storedValue(Patient patient, PiiField attribute) {
        return switch (attribute) {
            case CITIZEN_ID -> patient.getCitizenId();
            case PHONE_NUMBER -> patient.getPhoneNumber();
            case EMERGENCY_CONTACT_PHONE -> patient.getEmergencyContactPhone();
            case HEALTH_INSURANCE_NUMBER -> patient.getHealthInsuranceNumber();
        };
    }
}
