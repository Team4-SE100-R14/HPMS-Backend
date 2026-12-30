package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.monitoring.MedicalAlertResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.monitoring.MedicalAlert;
import com.hpms.entity.monitoring.MedicalAlertParameter;
import com.hpms.entity.monitoring.VitalSignsRecord;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.AlertStatus;
import com.hpms.exception.AlertErrorCode;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.service.monitoring.AlertPublisher;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MedicalAlertServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-27T09:00:00Z");

    @Mock
    private MedicalAlertRepository alertRepository;
    @Mock
    private MedicalAlertParameterRepository parameterRepository;
    @Mock
    private MedicalStaffRepository staffRepository;
    @Mock
    private AccountAuditRecorder audit;
    @Mock
    private AlertPublisher publisher;

    private MedicalAlertServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MedicalAlertServiceImpl(
                alertRepository, parameterRepository, staffRepository, audit, publisher,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void unacknowledged_returnsEmptyWithoutQuery_whenWardsEmpty() {
        assertThat(service.unacknowledged(List.of())).isEmpty();
        assertThat(service.unacknowledged(null)).isEmpty();
        verifyNoInteractions(alertRepository, parameterRepository);
    }

    @Test
    void unacknowledged_mapsTriggeredAlertsWithParameters() {
        MedicalAlert alert = sampleAlert("alt_1", "DEP_INPATIENT", AlertStatus.TRIGGERED.name());
        MedicalAlertParameter param = MedicalAlertParameter.builder()
                .alert(alert)
                .parameterName("SPO2")
                .measuredValue("88")
                .thresholdLevel("RED")
                .build();
        when(alertRepository.findByWardsAndStatus(eq(List.of("DEP_INPATIENT")), eq("TRIGGERED"), any(Pageable.class)))
                .thenReturn(List.of(alert));
        when(parameterRepository.findByAlertAlertIdInOrderByParameterName(List.of("alt_1")))
                .thenReturn(List.of(param));

        List<MedicalAlertResponse> result = service.unacknowledged(List.of("DEP_INPATIENT"));

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().alertCode()).isEqualTo("CB-26-0001");
        assertThat(result.getFirst().parameters()).hasSize(1);
        assertThat(result.getFirst().parameters().getFirst().parameter()).isEqualTo("SPO2");
    }

    @Test
    void acknowledge_throwsForbidden_whenActorHasNoStaffProfile() {
        when(staffRepository.findStaffIdByAccountId("usr_unknown")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.acknowledge("alt_1", "usr_unknown", List.of("DEP_INPATIENT")))
                .isInstanceOf(AppException.class)
                .extracting("code")
                .isEqualTo(SystemErrorCode.FORBIDDEN.code());
    }

    @Test
    void acknowledge_throwsNotFound_whenAlertOutsideCallerWards() {
        when(staffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.of("NV-26-0003"));
        when(alertRepository.findDetailById("alt_1"))
                .thenReturn(Optional.of(sampleAlert("alt_1", "DEP_ICU", AlertStatus.TRIGGERED.name())));

        assertThatThrownBy(() -> service.acknowledge("alt_1", "usr_nurse", List.of("DEP_INPATIENT")))
                .isInstanceOf(AppException.class)
                .extracting("code")
                .isEqualTo(AlertErrorCode.ALERT_NOT_FOUND.code());
    }

    @Test
    void acknowledge_auditsAndPublishes_onlyWhenCallerWinsRace() {
        MedicalStaff staff = MedicalStaff.builder().staffId("NV-26-0003").build();
        MedicalAlert triggered = sampleAlert("alt_1", "DEP_INPATIENT", AlertStatus.TRIGGERED.name());
        MedicalAlert acked = sampleAlert("alt_1", "DEP_INPATIENT", AlertStatus.ACKNOWLEDGED.name());
        acked.setHandledByStaff(staff);
        acked.setAcknowledgedAt(NOW);

        when(staffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.of("NV-26-0003"));
        when(staffRepository.getReferenceById("NV-26-0003")).thenReturn(staff);
        when(alertRepository.findDetailById("alt_1")).thenReturn(Optional.of(triggered), Optional.of(acked));
        when(alertRepository.acknowledgeIfTriggered("alt_1", staff, NOW)).thenReturn(1);
        when(parameterRepository.findByAlertAlertIdInOrderByParameterName(List.of("alt_1"))).thenReturn(List.of());

        MedicalAlertResponse response = service.acknowledge("alt_1", "usr_nurse", List.of("DEP_INPATIENT"));

        assertThat(response.status()).isEqualTo("ACKNOWLEDGED");
        assertThat(response.acknowledgedByStaffId()).isEqualTo("NV-26-0003");
        verify(audit).record(eq("usr_nurse"), eq(AuditConstants.ACTION_UPDATE),
                eq(AuditConstants.ENTITY_MEDICAL_ALERT), eq("alt_1"), any());
        verify(publisher).publishAcknowledged(any());
    }

    @Test
    void acknowledge_skipsAuditAndBroadcast_whenAlreadyAcknowledgedByAnotherStaff() {
        MedicalStaff staff = MedicalStaff.builder().staffId("NV-26-0003").build();
        MedicalAlert alreadyAcked = sampleAlert("alt_1", "DEP_INPATIENT", AlertStatus.ACKNOWLEDGED.name());

        when(staffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.of("NV-26-0003"));
        when(staffRepository.getReferenceById("NV-26-0003")).thenReturn(staff);
        when(alertRepository.findDetailById("alt_1")).thenReturn(Optional.of(alreadyAcked));
        when(alertRepository.acknowledgeIfTriggered("alt_1", staff, NOW)).thenReturn(0);
        when(parameterRepository.findByAlertAlertIdInOrderByParameterName(List.of("alt_1"))).thenReturn(List.of());

        MedicalAlertResponse response = service.acknowledge("alt_1", "usr_nurse", List.of("DEP_INPATIENT"));

        assertThat(response.status()).isEqualTo("ACKNOWLEDGED");
        verify(audit, never()).record(any(), any(), any(), any(), any());
        verify(publisher, never()).publishAcknowledged(any());
    }

    private static MedicalAlert sampleAlert(String alertId, String deptCode, String status) {
        Department dept = Department.builder().departmentCode(deptCode).departmentName("Ward").build();
        Patient patient = Patient.builder().patientId("BN-26-0001").fullName("Tran Van B").build();
        HealthRecord hr = HealthRecord.builder().recordId("HSSK-26-0001").patient(patient).build();
        InpatientRecord inp = InpatientRecord.builder().inpatientId("BA-26-0001").healthRecord(hr).build();
        VitalSignsRecord vitals = VitalSignsRecord.builder().vitalsId("vit_1").vitalsCode("SH-26-0001").build();
        return MedicalAlert.builder()
                .alertId(alertId)
                .alertCode("CB-26-0001")
                .severity("RED")
                .processingStatus(status)
                .department(dept)
                .inpatientRecord(inp)
                .vitalsRecord(vitals)
                .patientLocation(deptCode + " · 302 · Bed-302A")
                .detectedTime(NOW.minusSeconds(30))
                .eventSequence(42L)
                .build();
    }
}
