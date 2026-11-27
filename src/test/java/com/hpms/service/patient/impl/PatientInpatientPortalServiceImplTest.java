package com.hpms.service.patient.impl;

import com.hpms.dto.response.patient.PatientInpatientSummaryResponse;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.inpatient.InpatientSummaryRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientInpatientPortalServiceImplTest {

    @Mock private PatientRepository patientRepository;
    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private AccountAuditRecorder audit;

    private PatientInpatientPortalServiceImpl service;

    @BeforeEach
    void setUp() {
        Patient patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An").build();
        when(patientRepository.findByUser_UserId("usr_patient")).thenReturn(Optional.of(patient));
        service = new PatientInpatientPortalServiceImpl(new PortalPatientResolver(patientRepository, audit),
                inpatientRepository, audit);
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("The list has the discharged admissions of the account's patient: department, dates by the "
            + "hospital's day, the diagnoses and the conclusion")
    void list() {
        when(inpatientRepository.findPatientAdmissions(eq("BN-26-0001"), eq("DISCHARGED"), any())).thenReturn(
                new PageImpl<>(List.of(new InpatientSummaryRow("BA-26-0041", "Khoa Nội trú chung",
                        Instant.parse("2026-08-12T01:00:00Z"), Instant.parse("2026-08-18T18:30:00Z"),
                        "Viêm phổi, không xác định tác nhân", "J18", "Viêm phổi, tác nhân không xác định",
                        "Ổn định, tiếp tục uống thuốc theo đơn")), PageRequest.of(0, 10), 1));

        Page<PatientInpatientSummaryResponse> page = service.listDischargedAdmissions("usr_patient", null, PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(1);
        PatientInpatientSummaryResponse admission = page.getContent().get(0);
        assertThat(admission.inpatientId()).isEqualTo("BA-26-0041");
        assertThat(admission.departmentName()).isEqualTo("Khoa Nội trú chung");
        assertThat(admission.admittedAt()).isEqualTo(LocalDate.of(2026, 8, 12));
        // 18:30 UTC is already the next day in Vietnam
        assertThat(admission.dischargedAt()).isEqualTo(LocalDate.of(2026, 8, 19));
        assertThat(admission.status()).isEqualTo("DISCHARGED");
        assertThat(admission.admissionDiagnosis()).isEqualTo("Viêm phổi, không xác định tác nhân");
        assertThat(admission.diagnosis().icd10Code()).isEqualTo("J18");
        assertThat(admission.diagnosis().diseaseName()).isEqualTo("Viêm phổi, tác nhân không xác định");
        assertThat(admission.dischargeConclusion()).isEqualTo("Ổn định, tiếp tục uống thuốc theo đơn");
    }

    @Test
    @DisplayName("An admission without an ICD-10 code, a discharge conclusion or a discharge time has null for them")
    void missingParts() {
        when(inpatientRepository.findPatientAdmissions(any(), any(), any())).thenReturn(
                new PageImpl<>(List.of(new InpatientSummaryRow("BA-26-0020", "Khoa Nội trú chung",
                        Instant.parse("2026-03-03T01:00:00Z"), null, "Sốt xuất huyết", null, null, null)),
                        PageRequest.of(0, 10), 1));

        PatientInpatientSummaryResponse admission = service.listDischargedAdmissions("usr_patient", null, PageRequest.of(0, 10))
                .getContent().get(0);

        assertThat(admission.diagnosis()).isNull();
        assertThat(admission.dischargeConclusion()).isNull();
        assertThat(admission.dischargedAt()).isNull();
        assertThat(admission.admissionDiagnosis()).isEqualTo("Sốt xuất huyết");
    }

    @Test
    @DisplayName("A patient without admissions gets an empty page")
    void noAdmissions() {
        when(inpatientRepository.findPatientAdmissions(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        assertThat(service.listDischargedAdmissions("usr_patient", null, PageRequest.of(0, 10)).getContent()).isEmpty();
    }

    @Test
    @DisplayName("The read is recorded in the audit with the card and the count, and no clinical text")
    void isAudited() {
        when(inpatientRepository.findPatientAdmissions(any(), any(), any())).thenReturn(
                new PageImpl<>(List.of(new InpatientSummaryRow("BA-26-0041", "Khoa", Instant.now(), Instant.now(),
                        "Viêm phổi", "J18", "Viêm phổi", "Ổn định")), PageRequest.of(0, 10), 1));

        service.listDischargedAdmissions("usr_patient", null, PageRequest.of(0, 10));

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains("inpatient-records", "count").doesNotContain("Viêm phổi", "Ổn định");
    }

    @Test
    @DisplayName("Asking for another patient is refused with PAT_013 and nothing is read")
    void anotherPatient() {
        assertRefusedWith(() -> service.listDischargedAdmissions("usr_patient", "BN-26-0002", PageRequest.of(0, 10)), "PAT_013");

        verifyNoInteractions(inpatientRepository);
        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0002"),
                anyString());
    }

    @Test
    @DisplayName("An account that belongs to no patient is refused with PAT_014")
    void orphanAccount() {
        assertRefusedWith(() -> service.listDischargedAdmissions("usr_orphan", null, PageRequest.of(0, 10)), "PAT_014");

        verifyNoInteractions(inpatientRepository);
    }
}
