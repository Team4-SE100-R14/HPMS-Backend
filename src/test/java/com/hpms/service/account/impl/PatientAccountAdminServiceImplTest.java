package com.hpms.service.account.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.account.PatientAccountAdminResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.AccountAdministration;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientAccountAdminServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-27T13:30:00Z");
    private static final String PATIENT_CODE = "BN-26-0001";
    private static final String RECORD_ID = "HSSK-26-0001";
    private static final String ADMIN_USER_ID = "usr_admin_01";

    @Mock private PatientRepository patientRepository;
    @Mock private HealthRecordRepository healthRecordRepository;
    @Mock private AccountAdministration administration;
    @Mock private AccountAuditRecorder audit;
    @Mock private PiiProtector protector;
    @Mock private PlatformTransactionManager transactionManager;

    private PatientAccountAdminServiceImpl service;
    private Patient patient;
    private HealthRecord healthRecord;

    @BeforeEach
    void setUp() {
        UserAccount user = UserAccount.builder().userId("usr_pat_01").username(PATIENT_CODE)
                .isActive(true).mfaEnrolled(true).recoveryCodeRemaining(8).mustChangePassword(false).build();
        patient = Patient.builder().patientId(PATIENT_CODE).fullName("Nguyễn Văn An")
                .phoneNumber("enc_phone").citizenId("enc_cccd").user(user).build();
        healthRecord = HealthRecord.builder().recordId(RECORD_ID).patient(patient).status("ACTIVE").build();

        when(protector.maskedView(PiiField.PHONE_NUMBER, "enc_phone")).thenReturn("090xxxx567");
        when(protector.maskedView(PiiField.CITIZEN_ID, "enc_cccd")).thenReturn("079xxxxxx123");
        when(patientRepository.findById(PATIENT_CODE)).thenReturn(Optional.of(patient));
        when(healthRecordRepository.findByPatient_PatientId(PATIENT_CODE)).thenReturn(Optional.of(healthRecord));
        when(healthRecordRepository.findByPatientIdForUpdate(PATIENT_CODE)).thenReturn(Optional.of(healthRecord));
        when(healthRecordRepository.saveAndFlush(any(HealthRecord.class))).thenAnswer(call -> call.getArgument(0));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        service = new PatientAccountAdminServiceImpl(patientRepository, healthRecordRepository, administration,
                audit, protector, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    @Test
    @DisplayName("Locking a health record transitions it to LOCKED with metadata and records a LOCK audit entry")
    void locksActiveHealthRecord() {
        PatientAccountAdminResponse response = service.lockHealthRecord(
                PATIENT_CODE, "  Bệnh nhân đã tử vong, đóng hồ sơ lưu trữ  ", ADMIN_USER_ID);

        assertThat(healthRecord.getStatus()).isEqualTo("LOCKED");
        assertThat(healthRecord.getLockReason()).isEqualTo("Bệnh nhân đã tử vong, đóng hồ sơ lưu trữ");
        assertThat(healthRecord.getLockedAt()).isEqualTo(NOW);
        assertThat(healthRecord.getLockedBy()).isEqualTo(ADMIN_USER_ID);
        assertThat(healthRecord.getUpdatedAt()).isEqualTo(NOW);
        assertThat(response.healthRecordId()).isEqualTo(RECORD_ID);
        assertThat(response.healthRecordStatus()).isEqualTo("LOCKED");
        assertThat(response.healthRecordLockReason()).isEqualTo("Bệnh nhân đã tử vong, đóng hồ sơ lưu trữ");
        assertThat(response.healthRecordLockedAt()).isEqualTo(NOW);

        ArgumentCaptor<String> diffCaptor = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(ADMIN_USER_ID), eq(AuditConstants.ACTION_LOCK),
                eq(AuditConstants.ENTITY_HEALTH_RECORD), eq(RECORD_ID), diffCaptor.capture());
        assertThat(diffCaptor.getValue())
                .contains("\"patientId\":\"BN-26-0001\"")
                .contains("Bệnh nhân đã tử vong, đóng hồ sơ lưu trữ")
                .doesNotContain("enc_cccd")
                .doesNotContain("enc_phone");
    }

    @Test
    @DisplayName("Locking a health record works even when the patient has no portal login account")
    void locksHealthRecordWithoutPortalAccount() {
        patient.setUser(null);

        PatientAccountAdminResponse response = service.lockHealthRecord(
                PATIENT_CODE, "Hồ sơ trùng lặp đã hợp nhất", ADMIN_USER_ID);

        assertThat(response.status()).isEqualTo("NO_ACCOUNT");
        assertThat(response.healthRecordStatus()).isEqualTo("LOCKED");
        assertThat(response.healthRecordLockReason()).isEqualTo("Hồ sơ trùng lặp đã hợp nhất");
    }

    @Test
    @DisplayName("Locking an already-locked health record is refused with PAT_017 and audited")
    void refusesAlreadyLockedHealthRecord() {
        healthRecord.setStatus("LOCKED");
        healthRecord.setLockReason("Đã khóa trước đó");

        assertThatThrownBy(() -> service.lockHealthRecord(PATIENT_CODE, "Thử khóa lần hai", ADMIN_USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("PAT_017"));

        verify(healthRecordRepository, never()).saveAndFlush(any());
        verify(audit).recordRefusal(eq(ADMIN_USER_ID), eq(AuditConstants.ACTION_LOCK),
                eq(AuditConstants.ENTITY_HEALTH_RECORD), eq(RECORD_ID), contains("PAT_017"));
    }

    @Test
    @DisplayName("Locking fails with PAT_018 when the patient has no health record and records a refusal")
    void refusesWhenHealthRecordMissing() {
        when(healthRecordRepository.findByPatientIdForUpdate(PATIENT_CODE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.lockHealthRecord(PATIENT_CODE, "Lý do hợp lệ", ADMIN_USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("PAT_018"));

        verify(audit).recordRefusal(eq(ADMIN_USER_ID), eq(AuditConstants.ACTION_LOCK),
                eq(AuditConstants.ENTITY_HEALTH_RECORD), eq(PATIENT_CODE), contains("PAT_018"));
    }

    @Test
    @DisplayName("Locking rejects blank or overlong reasons and records a refusal without touching the DB")
    void refusesInvalidReason() {
        assertThatThrownBy(() -> service.lockHealthRecord(PATIENT_CODE, "   ", ADMIN_USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("SYS_006"));
        assertThatThrownBy(() -> service.lockHealthRecord(PATIENT_CODE, "x".repeat(501), ADMIN_USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("SYS_006"));

        verify(patientRepository, never()).findById(anyString());
        verify(healthRecordRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("List batch-loads health record statuses for the page")
    @SuppressWarnings("unchecked")
    void listIncludesHealthRecordState() {
        healthRecord.setStatus("LOCKED");
        healthRecord.setLockReason("Đóng hồ sơ");
        healthRecord.setLockedAt(NOW);
        when(patientRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(patient), PageRequest.of(0, 20), 1));
        when(healthRecordRepository.findByPatient_PatientIdIn(anyCollection())).thenReturn(List.of(healthRecord));

        Page<PatientAccountAdminResponse> page = service.list(null, PageRequest.of(0, 20));

        assertThat(page.getContent()).singleElement().satisfies(item -> {
            assertThat(item.healthRecordId()).isEqualTo(RECORD_ID);
            assertThat(item.healthRecordStatus()).isEqualTo("LOCKED");
            assertThat(item.healthRecordLockReason()).isEqualTo("Đóng hồ sơ");
            assertThat(item.healthRecordLockedAt()).isEqualTo(NOW);
        });
    }
}
