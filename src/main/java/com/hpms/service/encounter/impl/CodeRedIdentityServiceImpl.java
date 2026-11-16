package com.hpms.service.encounter.impl;

import com.hpms.config.CodeRedProperties;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.encounter.UnidentifiedCodeRedResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.encounter.CodeRedIdentityService;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.service.encounter.ReceptionQueues;
import com.hpms.service.patient.cache.PatientDetailCache;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiMasker;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.ProtectedPii;
import com.hpms.util.AuditJson;
import com.hpms.util.TextUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class CodeRedIdentityServiceImpl implements CodeRedIdentityService {

    private static final Logger log = LoggerFactory.getLogger(CodeRedIdentityServiceImpl.class);

    private final ClinicalEncounterRepository encounterRepository;
    private final PatientRepository patientRepository;
    private final PiiProtector protector;
    private final PatientDetailCache detailCache;
    private final AccountAuditRecorder audit;
    private final CodeRedProperties properties;
    private final Clock clock;

    public CodeRedIdentityServiceImpl(ClinicalEncounterRepository encounterRepository,
                                      PatientRepository patientRepository,
                                      PiiProtector protector,
                                      PatientDetailCache detailCache,
                                      AccountAuditRecorder audit,
                                      CodeRedProperties properties,
                                      Clock clock) {
        this.encounterRepository = encounterRepository;
        this.patientRepository = patientRepository;
        this.protector = protector;
        this.detailCache = detailCache;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public Page<UnidentifiedCodeRedResponse> listUnidentified(QueueViewer viewer, Pageable pageable) {
        if (!ReceptionQueues.visibleTo(viewer).contains(EncounterConstants.DEPARTMENT_EMERGENCY)) {
            audit.recordRefusal(viewer.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER_QUEUE,
                    null, AuditJson.object().put("unidentifiedCodeRed", true).build());
            throw new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN);
        }

        Instant now = clock.instant();
        Page<UnidentifiedCodeRedResponse> page = encounterRepository.findUnidentifiedCodeRed(pageable)
                .map(row -> UnidentifiedCodeRedResponse.from(row, now, properties.identityTtl()));

        audit.record(viewer.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER_QUEUE, null,
                AuditJson.object()
                        .put("unidentifiedCodeRed", true)
                        .put("resultCount", String.valueOf(page.getNumberOfElements()))
                        .build());
        return page;
    }

    @Override
    @Transactional
    public PatientSummaryResponse completeIdentity(String encounterId, RegisterPatientRequest identity,
                                                   String actorUserId) {
        ClinicalEncounter encounter = encounterRepository.findCodeRedForUpdate(encounterId)
                .orElseThrow(() -> new AppException(EncounterErrorCode.CODE_RED_VISIT_NOT_FOUND));
        Patient patient = encounter.getPatient();
        if (!Boolean.TRUE.equals(patient.getIsTemporary())) {
            throw new AppException(EncounterErrorCode.IDENTITY_ALREADY_COMPLETED);
        }

        ProtectedPii citizenId = protector.protect(PiiField.CITIZEN_ID, identity.citizenId());
        ProtectedPii insurance = protector.protect(PiiField.HEALTH_INSURANCE_NUMBER,
                TextUtil.normalizeCode(identity.healthInsuranceNumber()));
        ProtectedPii phone = protector.protect(PiiField.PHONE_NUMBER, identity.phoneNumber());
        ProtectedPii emergencyPhone = protector.protect(PiiField.EMERGENCY_CONTACT_PHONE,
                identity.emergencyContactPhone());
        if (citizenId.hash() != null && patientRepository.existsByCitizenIdHash(citizenId.hash())) {
            throw new AppException(PatientErrorCode.CITIZEN_ID_ALREADY_EXISTS);
        }
        if (insurance.hash() != null && patientRepository.existsByHealthInsuranceNumberHash(insurance.hash())) {
            throw new AppException(PatientErrorCode.INSURANCE_NUMBER_ALREADY_EXISTS);
        }

        String temporaryName = patient.getFullName();
        patient.setFullName(TextUtil.collapseWhitespace(identity.fullName()));
        patient.setDateOfBirth(identity.dateOfBirth());
        patient.setGender(identity.gender());
        patient.setCitizenId(citizenId.ciphertext());
        patient.setCitizenIdHash(citizenId.hash());
        patient.setPhoneNumber(phone.ciphertext());
        patient.setPhoneNumberHash(phone.hash());
        patient.setAddress(TextUtil.blankToNull(identity.address()));
        patient.setHealthInsuranceNumber(insurance.ciphertext());
        patient.setHealthInsuranceNumberHash(insurance.hash());
        patient.setEmergencyContactName(identity.emergencyContactName().strip());
        patient.setEmergencyContactPhone(emergencyPhone.ciphertext());
        patient.setUpdatedAt(clock.instant());
        patient.completeIdentity();
        patientRepository.saveAndFlush(patient);
        detailCache.evict(patient.getPatientId());

        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PATIENT, patient.getPatientId(),
                AuditJson.object()
                        .put("encounterId", encounter.getEncounterId())
                        .put("previousName", temporaryName)
                        .put("previousTemporary", true)
                        .put("hasCitizenId", citizenId.hash() != null)
                        .put("hasHealthInsurance", insurance.hash() != null)
                        .build());
        log.info("Identity of patient {} completed for Code Red visit {} by user ID: {}",
                patient.getPatientId(), encounter.getEncounterId(), actorUserId);

        return new PatientSummaryResponse(patient.getPatientId(), encounter.getHealthRecord().getRecordId(),
                patient.getFullName(), patient.getDateOfBirth(), patient.getGender(),
                PiiMasker.mask(PiiField.CITIZEN_ID, TextUtil.blankToNull(identity.citizenId())),
                PiiMasker.mask(PiiField.PHONE_NUMBER, identity.phoneNumber()), patient.getRegistrationDate());
    }
}
