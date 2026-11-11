package com.hpms.service.patient.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.patient.PatientRegisteredResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.patient.PatientRegistrationService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.ProtectedPii;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Locale;

/**
 * Registers a patient and the lifetime health record in one transaction, so a patient never exists without a
 * record. The transaction is opened here with a {@link TransactionTemplate} instead of {@code @Transactional}
 * because a busy database (lock timeout) is retried, and each retry needs a fresh transaction.
 */
@Service
public class PatientRegistrationServiceImpl implements PatientRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(PatientRegistrationServiceImpl.class);

    private final PatientRepository patientRepository;
    private final HealthRecordRepository healthRecordRepository;
    private final CodeGenerator codeGenerator;
    private final PiiProtector protector;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public PatientRegistrationServiceImpl(PatientRepository patientRepository,
                                          HealthRecordRepository healthRecordRepository,
                                          CodeGenerator codeGenerator,
                                          PiiProtector protector,
                                          AccountAuditRecorder audit,
                                          Clock clock,
                                          PlatformTransactionManager transactionManager) {
        this.patientRepository = patientRepository;
        this.healthRecordRepository = healthRecordRepository;
        this.codeGenerator = codeGenerator;
        this.protector = protector;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public PatientRegisteredResponse register(RegisterPatientRequest request, String actorUserId) {
        for (int attempt = 1; attempt <= PatientConstants.MAX_REGISTRATION_ATTEMPTS; attempt++) {
            try {
                return transaction.execute(status -> registerOnce(request, actorUserId));
            } catch (DataIntegrityViolationException e) {
                // Two registrations with the same identifier raced and the database's UNIQUE constraint decided.
                // The failed transaction is gone, so look at what exists now to tell the receptionist why.
                throw conflictOrElse(request, e);
            } catch (TransientDataAccessException e) {
                log.warn("Patient registration attempt {} of {} failed on a busy database: {}", attempt,
                        PatientConstants.MAX_REGISTRATION_ATTEMPTS, e.getClass().getSimpleName());
            }
        }
        throw new AppException(PatientErrorCode.REGISTRATION_BUSY);
    }

    private PatientRegisteredResponse registerOnce(RegisterPatientRequest request, String actorUserId) {
        ProtectedPii citizenId = protector.protect(PiiField.CITIZEN_ID, request.citizenId());
        ProtectedPii insurance = protector.protect(PiiField.HEALTH_INSURANCE_NUMBER,
                normalizeInsurance(request.healthInsuranceNumber()));
        ProtectedPii phone = protector.protect(PiiField.PHONE_NUMBER, request.phoneNumber());
        ProtectedPii emergencyPhone = protector.protect(PiiField.EMERGENCY_CONTACT_PHONE,
                request.emergencyContactPhone());

        requireNoConflict(citizenId.hash(), insurance.hash());
        boolean phoneShared = patientRepository.existsByPhoneNumberHash(phone.hash());

        LocalDate today = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        String patientId = codeGenerator.next(PatientConstants.PATIENT_CODE_PREFIX);
        Patient patient = patientRepository.saveAndFlush(Patient.builder()
                .patientId(patientId)
                .fullName(request.fullName().strip().replaceAll("\\s+", " "))
                .dateOfBirth(request.dateOfBirth())
                .gender(request.gender())
                .citizenId(citizenId.ciphertext()).citizenIdHash(citizenId.hash())
                .citizenIdMasked(citizenId.masked())
                .phoneNumber(phone.ciphertext()).phoneNumberHash(phone.hash()).phoneNumberMasked(phone.masked())
                .address(blankToNull(request.address()))
                .healthInsuranceNumber(insurance.ciphertext()).healthInsuranceNumberHash(insurance.hash())
                .emergencyContactName(request.emergencyContactName().strip())
                .emergencyContactPhone(emergencyPhone.ciphertext())
                .emergencyContactPhoneMasked(emergencyPhone.masked())
                .registrationDate(today)
                .createdAt(clock.instant())
                .updatedAt(clock.instant())
                .build());

        String recordId = codeGenerator.next(PatientConstants.HEALTH_RECORD_CODE_PREFIX);
        healthRecordRepository.saveAndFlush(HealthRecord.builder()
                .recordId(recordId)
                .patient(patient)
                .createdDate(today)
                .createdAt(clock.instant())
                .updatedAt(clock.instant())
                .build());

        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PATIENT, patientId,
                AuditJson.object()
                        .put("healthRecordId", recordId)
                        .put("hasCitizenId", citizenId.hash() != null)
                        .put("hasHealthInsurance", insurance.hash() != null)
                        .put("phoneSharedWithOtherPatient", phoneShared)
                        .build());
        log.info("Patient {} registered by user ID: {}", patientId, actorUserId);

        return new PatientRegisteredResponse(new PatientSummaryResponse(patientId, recordId, patient.getFullName(),
                patient.getDateOfBirth(), patient.getGender(), patient.getCitizenIdMasked(),
                patient.getPhoneNumberMasked(), patient.getRegistrationDate()), phoneShared);
    }

    private void requireNoConflict(String citizenIdHash, String insuranceHash) {
        if (citizenIdHash != null && patientRepository.existsByCitizenIdHash(citizenIdHash)) {
            throw new AppException(PatientErrorCode.CITIZEN_ID_ALREADY_EXISTS);
        }
        if (insuranceHash != null && patientRepository.existsByHealthInsuranceNumberHash(insuranceHash)) {
            throw new AppException(PatientErrorCode.INSURANCE_NUMBER_ALREADY_EXISTS);
        }
    }

    private AppException conflictOrElse(RegisterPatientRequest request, DataIntegrityViolationException cause) {
        String citizenIdHash = protector.searchHash(PiiField.CITIZEN_ID, blankToNull(request.citizenId()));
        String insuranceHash = protector.searchHash(PiiField.HEALTH_INSURANCE_NUMBER,
                normalizeInsurance(request.healthInsuranceNumber()));
        try {
            transaction.executeWithoutResult(status -> requireNoConflict(citizenIdHash, insuranceHash));
        } catch (AppException conflict) {
            return conflict;
        }
        return new AppException(SystemErrorCode.DATABASE_ERROR, cause);
    }

    private static String normalizeInsurance(String value) {
        String stripped = blankToNull(value);
        return stripped == null ? null : stripped.toUpperCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
