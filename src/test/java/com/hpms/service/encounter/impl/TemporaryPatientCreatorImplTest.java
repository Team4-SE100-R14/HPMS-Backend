package com.hpms.service.encounter.impl;

import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.ProtectedPii;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TemporaryPatientCreatorImplTest {

    private static final Instant NOW = Instant.parse("2026-11-16T20:30:00Z");

    @Mock private PatientRepository patientRepository;
    @Mock private HealthRecordRepository healthRecordRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private PiiProtector protector;

    private TemporaryPatientCreatorImpl creator;

    @BeforeEach
    void setUp() {
        when(codeGenerator.next("BN")).thenReturn("BN-26-0450");
        when(codeGenerator.next("HSSK")).thenReturn("HSSK-26-0450");
        when(protector.protect(any(PiiField.class), anyString()))
                .thenAnswer(call -> new ProtectedPii("enc:" + call.getArgument(1), "hash:" + call.getArgument(1)));
        when(patientRepository.saveAndFlush(any(Patient.class))).thenAnswer(call -> call.getArgument(0));
        when(healthRecordRepository.saveAndFlush(any(HealthRecord.class))).thenAnswer(call -> call.getArgument(0));
        creator = new TemporaryPatientCreatorImpl(patientRepository, healthRecordRepository, codeGenerator, protector,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("The patient is named after the year and number of its code, so two years never share a name")
    void theNameCarriesTheYear() {
        HealthRecord record = creator.create();

        assertThat(record.getPatient().getPatientId()).isEqualTo("BN-26-0450");
        assertThat(record.getPatient().getFullName()).isEqualTo("CODE RED - 26-0450");
        assertThat(record.getRecordId()).isEqualTo("HSSK-26-0450");
    }

    @Test
    @DisplayName("The patient is temporary, carries placeholders, and has no identifier that could collide or be searched")
    void theTemporaryPatient() {
        creator.create();

        ArgumentCaptor<Patient> saved = ArgumentCaptor.forClass(Patient.class);
        verify(patientRepository).saveAndFlush(saved.capture());
        Patient patient = saved.getValue();
        assertThat(patient.getIsTemporary()).isTrue();
        assertThat(patient.getDateOfBirth()).isEqualTo(LocalDate.of(1900, 1, 1));
        assertThat(patient.getGender()).isEqualTo("OTHER");
        assertThat(patient.getCitizenId()).isNull();
        assertThat(patient.getCitizenIdHash()).isNull();
        assertThat(patient.getHealthInsuranceNumber()).isNull();
        assertThat(patient.getHealthInsuranceNumberHash()).isNull();
        // the placeholder phone is stored encrypted but with no blind index, so no lookup by phone finds it
        assertThat(patient.getPhoneNumber()).startsWith("enc:");
        assertThat(patient.getPhoneNumberHash()).isNull();
        assertThat(patient.getEmergencyContactPhone()).startsWith("enc:");
        assertThat(patient.getRegistrationDate()).isEqualTo(LocalDate.of(2026, 11, 17));
    }
}
