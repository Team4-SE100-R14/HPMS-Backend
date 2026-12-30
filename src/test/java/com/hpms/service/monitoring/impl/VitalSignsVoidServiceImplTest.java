package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.monitoring.VoidVitalsRequest;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.monitoring.MedicalAlert;
import com.hpms.entity.monitoring.MedicalAlertParameter;
import com.hpms.entity.monitoring.VitalSignsRecord;
import com.hpms.enums.InpatientStatus;
import com.hpms.enums.VitalParameter;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.exception.VitalSignErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.repository.monitoring.VitalParameterResultRepository;
import com.hpms.repository.monitoring.VitalSignsRecordRepository;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.AlertSuppression;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VitalSignsVoidServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-27T09:30:00Z");

    @Mock
    private VitalSignsRecordRepository vitalsRepository;
    @Mock
    private VitalParameterResultRepository resultRepository;
    @Mock
    private MedicalAlertRepository alertRepository;
    @Mock
    private MedicalAlertParameterRepository alertParameterRepository;
    @Mock
    private MedicalStaffRepository staffRepository;
    @Mock
    private AlertSuppression suppression;
    @Mock
    private AlertPublisher publisher;
    @Mock
    private AccountAuditRecorder audit;

    private VitalSignsVoidServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new VitalSignsVoidServiceImpl(
                vitalsRepository, resultRepository, alertRepository, alertParameterRepository,
                staffRepository, suppression, publisher, audit, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void voidSheet_rejectsShortReasonAfterTrim() {
        when(staffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.of("NV-26-0003"));

        assertThatThrownBy(() -> service.voidSheet("vit_1", new VoidVitalsRequest("  abc "), "usr_nurse",
                List.of("DEP_INPATIENT")))
                .isInstanceOf(AppException.class)
                .extracting("code")
                .isEqualTo(SystemErrorCode.INVALID_PARAMETER.code());
    }

    @Test
    void voidSheet_rejectsAlreadyVoidedSheet() {
        VitalSignsRecord sheet = sampleSheet("DEP_INPATIENT", InpatientStatus.UNDER_TREATMENT.name());
        sheet.setVoidedAt(NOW.minusSeconds(60));
        when(staffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.of("NV-26-0003"));
        when(vitalsRepository.findByIdForUpdate("vit_1")).thenReturn(Optional.of(sheet));

        assertThatThrownBy(() -> service.voidSheet("vit_1", new VoidVitalsRequest("Nhập nhầm bệnh nhân"),
                "usr_nurse", List.of("DEP_INPATIENT")))
                .isInstanceOf(AppException.class)
                .extracting("code")
                .isEqualTo(VitalSignErrorCode.VITAL_SIGN_ALREADY_VOIDED.code());
    }

    @Test
    void voidSheet_rejectsDischargedInpatient() {
        VitalSignsRecord sheet = sampleSheet("DEP_INPATIENT", InpatientStatus.DISCHARGED.name());
        when(staffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.of("NV-26-0003"));
        when(vitalsRepository.findByIdForUpdate("vit_1")).thenReturn(Optional.of(sheet));

        assertThatThrownBy(() -> service.voidSheet("vit_1", new VoidVitalsRequest("Nhập nhầm chỉ số"),
                "usr_nurse", List.of("DEP_INPATIENT")))
                .isInstanceOf(AppException.class)
                .extracting("code")
                .isEqualTo(VitalSignErrorCode.VITAL_SIGN_VOID_NOT_ALLOWED.code());
    }

    @Test
    void voidSheet_marksVoidedAuditsResetsOwnedCooldownAndPublishesEvent() {
        MedicalStaff staff = MedicalStaff.builder().staffId("NV-26-0003").fullName("Mary").build();
        VitalSignsRecord sheet = sampleSheet("DEP_INPATIENT", InpatientStatus.UNDER_TREATMENT.name());
        MedicalAlert alert = MedicalAlert.builder().alertId("alt_1").alertCode("CB-26-0001").build();
        MedicalAlertParameter param = MedicalAlertParameter.builder().alert(alert).parameterName("SPO2").build();

        when(staffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.of("NV-26-0003"));
        when(staffRepository.getReferenceById("NV-26-0003")).thenReturn(staff);
        when(vitalsRepository.findByIdForUpdate("vit_1")).thenReturn(Optional.of(sheet));
        when(alertRepository.findByVitalsRecordVitalsId("vit_1")).thenReturn(List.of(alert));
        when(alertParameterRepository.findByAlertAlertIdInOrderByParameterName(List.of("alt_1")))
                .thenReturn(List.of(param));
        when(alertParameterRepository.latestAlertIds(eq("BA-26-0001"), eq("SPO2"), any(Pageable.class)))
                .thenReturn(List.of("alt_1"));
        when(vitalsRepository.findValidByInpatient(eq("BA-26-0001"), any(Pageable.class))).thenReturn(List.of());

        VitalSignsResponse response = service.voidSheet("vit_1", new VoidVitalsRequest("  Đo sai thiết bị  "),
                "usr_nurse", List.of("DEP_INPATIENT"));

        assertThat(response.voided()).isTrue();
        assertThat(response.voidReason()).isEqualTo("Đo sai thiết bị");
        verify(vitalsRepository).saveAndFlush(sheet);
        verify(audit).record(eq("usr_nurse"), eq(AuditConstants.ACTION_CANCEL),
                eq(AuditConstants.ENTITY_VITAL_SIGNS), eq("vit_1"), any());
        verify(suppression).reset("BA-26-0001", VitalParameter.SPO2);
        verify(publisher).publishVoided(any());
    }

    private static VitalSignsRecord sampleSheet(String deptCode, String inpatientStatus) {
        Department dept = Department.builder().departmentCode(deptCode).build();
        InpatientRecord inpatient = InpatientRecord.builder()
                .inpatientId("BA-26-0001")
                .admittingDepartment(dept)
                .status(inpatientStatus)
                .build();
        MedicalStaff recorder = MedicalStaff.builder().staffId("NV-26-0003").fullName("Mary").build();
        return VitalSignsRecord.builder()
                .vitalsId("vit_1")
                .vitalsCode("SH-26-0001")
                .inpatientRecord(inpatient)
                .recordedBy(recorder)
                .recordedDateTime(NOW.minusSeconds(300))
                .build();
    }
}
