package com.hpms.service.report.impl;

import com.hpms.dto.response.report.VitalTrendReportResponse;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.enums.VitalParameter;
import com.hpms.enums.VitalResolution;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.monitoring.VitalThresholdConfigRepository;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.report.VitalTrendRepository;
import com.hpms.repository.report.VitalTrendRepository.SheetRow;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VitalTrendReportServiceImplTest {

    @Mock private VitalTrendRepository repository;
    @Mock private VitalThresholdConfigRepository thresholdRepository;
    @Mock private HealthRecordRepository healthRecordRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private EncounterAccessPolicy accessPolicy;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager txManager;

    private VitalTrendReportServiceImpl service;

    @BeforeEach
    void setUp() {
        TransactionStatus status = new SimpleTransactionStatus();
        when(txManager.getTransaction(any())).thenReturn(status);
        when(accessPolicy.staffIdOf("usr_doc")).thenReturn(Optional.of("NV-DOC-01"));
        when(healthRecordRepository.findByPatient_PatientId("BN-26-0001"))
                .thenReturn(Optional.of(HealthRecord.builder().recordId("HR-1").build()));
        when(encounterRepository.existsByPatient_PatientIdAndDoctor_StaffId("BN-26-0001", "NV-DOC-01"))
                .thenReturn(true);
        when(thresholdRepository.findAll()).thenReturn(List.of());

        service = new VitalTrendReportServiceImpl(
                repository, thresholdRepository, healthRecordRepository, encounterRepository, inpatientRepository,
                accessPolicy, audit, Clock.fixed(Instant.parse("2026-10-15T03:00:00Z"), ZoneOffset.UTC), txManager);
    }

    @Test
    @DisplayName("RT-02: only the breaching parameter is marked alerted, not all 6 parameters on the same sheet")
    void perParameterAlerting() {
        SheetRow spo2Breach = sheet(Instant.parse("2026-10-10T03:00:00Z"), "SPO2", true);
        SheetRow normalSheet = sheet(Instant.parse("2026-10-11T03:00:00Z"), "", false);
        when(repository.sheetsOf("BN-26-0001")).thenReturn(List.of(spo2Breach, normalSheet));

        VitalTrendReportResponse report = service.generate(
                "BN-26-0001", List.of(VitalParameter.values()), VitalResolution.MONTH, "usr_doc");

        Map<VitalParameter, VitalTrendReportResponse.Series> byParam = report.series().stream()
                .collect(Collectors.toMap(VitalTrendReportResponse.Series::parameter, s -> s));

        assertThat(byParam.get(VitalParameter.SPO2).points())
                .extracting(VitalTrendReportResponse.Point::alerted)
                .containsExactly(true, false);
        assertThat(byParam.get(VitalParameter.SPO2).buckets().get(0).alertedCount()).isEqualTo(1L);

        for (VitalParameter other : List.of(
                VitalParameter.SYSTOLIC_BP, VitalParameter.DIASTOLIC_BP, VitalParameter.PULSE_RATE,
                VitalParameter.TEMPERATURE, VitalParameter.RESPIRATORY_RATE)) {
            assertThat(byParam.get(other).points())
                    .as("Parameter %s must not inherit SPO2 alert", other)
                    .extracting(VitalTrendReportResponse.Point::alerted)
                    .containsExactly(false, false);
            assertThat(byParam.get(other).buckets().get(0).alertedCount()).isZero();
        }
    }

    private static SheetRow sheet(Instant recordedAt, String alertedParameters, boolean alerted) {
        return new SheetRow() {
            @Override public String getVitalsId() { return "VIT-1"; }
            @Override public Instant getRecordedAt() { return recordedAt; }
            @Override public Integer getSystolicBp() { return 120; }
            @Override public Integer getDiastolicBp() { return 80; }
            @Override public Integer getPulseRate() { return 75; }
            @Override public Integer getSpo2() { return 88; }
            @Override public BigDecimal getTemperature() { return BigDecimal.valueOf(36.8); }
            @Override public Integer getRespiratoryRate() { return 18; }
            @Override public Boolean getAlerted() { return alerted; }
            @Override public String getAlertedParameters() { return alertedParameters; }
        };
    }
}
