package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.TemporaryPatientCreator;
import com.hpms.service.security.pii.PiiProtector;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

@Component
public class TemporaryPatientCreatorImpl implements TemporaryPatientCreator {

    private final PatientRepository patientRepository;
    private final HealthRecordRepository healthRecordRepository;
    private final CodeGenerator codeGenerator;
    private final PiiProtector protector;
    private final Clock clock;

    public TemporaryPatientCreatorImpl(PatientRepository patientRepository,
                                       HealthRecordRepository healthRecordRepository,
                                       CodeGenerator codeGenerator,
                                       PiiProtector protector,
                                       Clock clock) {
        this.patientRepository = patientRepository;
        this.healthRecordRepository = healthRecordRepository;
        this.codeGenerator = codeGenerator;
        this.protector = protector;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public HealthRecord create() {
        Instant now = clock.instant();
        LocalDate today = now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        String patientId = codeGenerator.next(PatientConstants.PATIENT_CODE_PREFIX);

        // The placeholder phone number is stored encrypted like any other but without a blind index, so no lookup by
        // phone number ever finds a temporary patient.
        String placeholderPhone = protector.protect(PiiField.PHONE_NUMBER,
                EncounterConstants.TEMPORARY_PATIENT_PHONE).ciphertext();
        String placeholderContactPhone = protector.protect(PiiField.EMERGENCY_CONTACT_PHONE,
                EncounterConstants.TEMPORARY_PATIENT_PHONE).ciphertext();

        Patient patient = patientRepository.saveAndFlush(Patient.builder()
                .patientId(patientId)
                .fullName(EncounterConstants.CODE_RED_NAME_PREFIX + patientId.substring(patientId.lastIndexOf('-') + 1))
                .dateOfBirth(EncounterConstants.TEMPORARY_PATIENT_BIRTH_DATE)
                .gender(EncounterConstants.TEMPORARY_PATIENT_GENDER)
                .phoneNumber(placeholderPhone)
                .emergencyContactName(EncounterConstants.TEMPORARY_PATIENT_CONTACT_NAME)
                .emergencyContactPhone(placeholderContactPhone)
                .isTemporary(true)
                .registrationDate(today)
                .createdAt(now)
                .updatedAt(now)
                .build());

        return healthRecordRepository.saveAndFlush(HealthRecord.builder()
                .recordId(codeGenerator.next(PatientConstants.HEALTH_RECORD_CODE_PREFIX))
                .patient(patient)
                .createdDate(today)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }
}
