package com.hpms.service.patient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AccountConstants;
import com.hpms.enums.EncounterStatus;
import com.hpms.dto.response.patient.OwnUnmaskResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.consultation.ChronicConditionRow;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.service.patient.PatientPortalService;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class PatientPortalServiceImpl implements PatientPortalService {

    private static final Logger log = LoggerFactory.getLogger(PatientPortalServiceImpl.class);

    private static final String CARD_PROFILE = "profile";
    private static final String CARD_UNMASK = "unmask";

    private final PortalPatientResolver patients;
    private final HealthRecordRepository healthRecordRepository;
    private final DrugAllergyHistoryRepository allergyRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final PiiProtector protector;
    private final AccountAuditRecorder audit;

    public PatientPortalServiceImpl(PortalPatientResolver patients,
                                    HealthRecordRepository healthRecordRepository,
                                    DrugAllergyHistoryRepository allergyRepository,
                                    ClinicalEncounterRepository encounterRepository,
                                    PiiProtector protector,
                                    AccountAuditRecorder audit) {
        this.patients = patients;
        this.healthRecordRepository = healthRecordRepository;
        this.allergyRepository = allergyRepository;
        this.encounterRepository = encounterRepository;
        this.protector = protector;
        this.audit = audit;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public PatientProfileResponse profile(String userId, String requestedPatientId) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_PROFILE);

        String healthRecordId = healthRecordRepository.findByPatient_PatientId(patient.getPatientId())
                .map(HealthRecord::getRecordId).orElse(null);
        List<PatientProfileResponse.Allergy> allergies = allergyRepository
                .findActiveByPatientId(patient.getPatientId()).stream().map(PatientPortalServiceImpl::toAllergy)
                .toList();
        List<PatientProfileResponse.ChronicCondition> chronicConditions = encounterRepository
                .findChronicConditions(patient.getPatientId(), EncounterStatus.COMPLETED.name()).stream()
                .map(PatientPortalServiceImpl::toChronicCondition).toList();

        PatientProfileResponse profile = new PatientProfileResponse(patient.getPatientId(), healthRecordId,
                patient.getFullName(), patient.getDateOfBirth(), patient.getGender(), patient.getAddress(),
                protector.maskedView(PiiField.CITIZEN_ID, patient.getCitizenId()),
                protector.maskedView(PiiField.PHONE_NUMBER, patient.getPhoneNumber()),
                new PatientProfileResponse.EmergencyContact(patient.getEmergencyContactName(),
                        protector.maskedView(PiiField.EMERGENCY_CONTACT_PHONE, patient.getEmergencyContactPhone())),
                decryptStoredValue(patient.getHealthInsuranceNumber(), patient.getPatientId()),
                patient.getRegistrationDate(), allergies, chronicConditions);

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_PROFILE)
                        .put("allergyCount", String.valueOf(allergies.size()))
                        .put("chronicConditionCount", String.valueOf(chronicConditions.size()))
                        .build());
        return profile;
    }

    /**
     * Not read-only for the same reason as {@link #profile}: the audit entry is written before the values leave the
     * service, so nothing is revealed that was not recorded.
     */
    @Override
    @Transactional
    public OwnUnmaskResponse unmask(String userId, String requestedPatientId, List<PiiField> attributes) {
        Set<PiiField> wanted = new LinkedHashSet<>(attributes);
        for (PiiField attribute : wanted) {
            if (!attribute.isMasked()) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Thuộc tính này không thuộc phạm vi che dữ liệu nên không có thao tác xem đầy đủ");
            }
        }
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_UNMASK);

        Map<PiiField, String> values = new LinkedHashMap<>();
        for (PiiField attribute : wanted) {
            values.put(attribute, decryptStoredValue(storedValue(patient, attribute), patient.getPatientId()));
        }

        // names of what was revealed, never the values
        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_UNMASK)
                        .put("attributes", wanted.stream().map(PiiField::name).toList())
                        .build());
        return new OwnUnmaskResponse(values);
    }

    private static String storedValue(Patient patient, PiiField attribute) {
        return switch (attribute) {
            case CITIZEN_ID -> patient.getCitizenId();
            case PHONE_NUMBER -> patient.getPhoneNumber();
            case EMERGENCY_CONTACT_PHONE -> patient.getEmergencyContactPhone();
            case HEALTH_INSURANCE_NUMBER -> patient.getHealthInsuranceNumber();
        };
    }

    /** The plaintext of a stored value; a value that cannot be decrypted is never shown as it is. */
    private String decryptStoredValue(String stored, String patientId) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return protector.reveal(stored);
        } catch (PiiDecryptionException e) {
            log.error("A stored value of patient ID: {} could not be decrypted", patientId);
            throw new AppException(PatientErrorCode.PII_DECRYPTION_FAILED);
        }
    }

    private static PatientProfileResponse.ChronicCondition toChronicCondition(ChronicConditionRow row) {
        return new PatientProfileResponse.ChronicCondition(row.icd10Code(), row.diseaseName(),
                row.firstDiagnosedAt().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate(),
                row.lastDiagnosedAt().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate());
    }

    private static PatientProfileResponse.Allergy toAllergy(DrugAllergyRow row) {
        return new PatientProfileResponse.Allergy(row.activeIngredient(), row.severity(),
                row.clinicalManifestation(), row.recordedDate());
    }
}
