package com.hpms.service.patient.impl;

import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.patient.PatientRegisteredResponse;
import com.hpms.exception.AppException;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.entity.patient.Patient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientRegistrationServiceImplTest {

    private static final RegisterPatientRequest REQUEST = new RegisterPatientRequest("Nguyễn Văn A",
            LocalDate.of(1990, 5, 17), "MALE", "0905000001", "Lê Thị B", "0906000002", "079090000001", null, null);

    @Mock private PatientRepository patientRepository;
    @Mock private HealthRecordRepository healthRecordRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private PatientRegistrationServiceImpl service;

    @BeforeEach
    void setUp() {
        PiiProtector protector = new PiiProtector(new AesGcmPiiCipher(new byte[32]), new PiiBlindIndex(new byte[32]));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        when(codeGenerator.next("BN")).thenReturn("BN-26-0001");
        when(codeGenerator.next("HSSK")).thenReturn("HSSK-26-0001");
        when(patientRepository.saveAndFlush(any(Patient.class))).thenAnswer(call -> call.getArgument(0));
        service = new PatientRegistrationServiceImpl(patientRepository, healthRecordRepository, codeGenerator,
                protector, audit, Clock.fixed(Instant.parse("2026-11-11T03:00:00Z"), ZoneOffset.UTC),
                transactionManager);
    }

    @Test
    @DisplayName("A registration that hits a busy database is retried and then succeeds")
    void retriesWhenDatabaseIsBusy() {
        when(patientRepository.existsByPhoneNumberHash(anyString()))
                .thenThrow(new CannotAcquireLockException("busy"))
                .thenThrow(new CannotAcquireLockException("busy"))
                .thenReturn(false);

        PatientRegisteredResponse response = service.register(REQUEST, "usr_1");

        assertThat(response.patient().patientId()).isEqualTo("BN-26-0001");
        assertThat(response.patient().healthRecordId()).isEqualTo("HSSK-26-0001");
        verify(patientRepository, times(3)).existsByPhoneNumberHash(anyString());
    }

    @Test
    @DisplayName("After three busy attempts the receptionist is told the system is busy, and nothing is saved")
    void givesUpAfterThreeAttempts() {
        when(patientRepository.existsByPhoneNumberHash(anyString())).thenThrow(new CannotAcquireLockException("busy"));

        assertThatThrownBy(() -> service.register(REQUEST, "usr_1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo("PAT_011"));

        verify(patientRepository, times(3)).existsByPhoneNumberHash(anyString());
        verify(patientRepository, never()).saveAndFlush(any());
        verify(audit, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Losing a race on the citizen ID unique constraint is reported as a duplicate, not a server error")
    void raceOnCitizenIdBecomesConflict() {
        // The first check sees nobody, the database rejects the insert, and the re-check sees the winner
        when(patientRepository.existsByCitizenIdHash(anyString())).thenReturn(false, true);
        when(patientRepository.saveAndFlush(any(Patient.class))).thenThrow(new DataIntegrityViolationException("uq"));

        assertThatThrownBy(() -> service.register(REQUEST, "usr_1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo("PAT_002"));
        verify(patientRepository, times(1)).saveAndFlush(any());
    }

    @Test
    @DisplayName("An integrity error unrelated to the identifiers stays a database error")
    void otherIntegrityErrorIsDatabaseError() {
        when(patientRepository.saveAndFlush(any(Patient.class))).thenThrow(new DataIntegrityViolationException("x"));

        assertThatThrownBy(() -> service.register(REQUEST, "usr_1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo("SYS_005"));
    }
}
