package com.hpms.service.inpatient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.inpatient.InpatientQueueItemResponse;
import com.hpms.exception.AppException;
import com.hpms.repository.inpatient.InpatientQueueRow;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.service.encounter.Caller;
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
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The queue of patients waiting for a bed: whose departments are read, what comes back and what is traced. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InpatientQueueServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");
    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private AccountAuditRecorder audit;

    private InpatientQueueServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new InpatientQueueServiceImpl(inpatientRepository, audit, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("The caller reads the waiting records of all their departments, as items with the time waited")
    void listsTheWaitingRecordsOfTheCallersDepartments() {
        InpatientQueueRow waitingTwoHours = row("BA-26-0001", "DEP_INPATIENT", NOW.minusSeconds(2 * 3600));
        when(inpatientRepository.findQueueRows(any(), eq("INITIALIZED"), eq(PAGE)))
                .thenReturn(new PageImpl<>(List.of(waitingTwoHours), PAGE, 1));

        Page<InpatientQueueItemResponse> waiting = service.listWaitingQueue(
                nurseOf("DEP_INPATIENT", "DEP_CARDIOLOGY"), null, PAGE);

        assertThat(waiting.getContent()).singleElement().satisfies(item -> {
            assertThat(item.inpatientId()).isEqualTo("BA-26-0001");
            assertThat(item.patientFullName()).isEqualTo("Nguyễn Văn An");
            assertThat(item.attendingDoctor().staffId()).isEqualTo("NV-26-0005");
            assertThat(item.waitingMinutes()).isEqualTo(120);
        });
        assertThat(departmentsQueried()).containsExactlyInAnyOrder("DEP_INPATIENT", "DEP_CARDIOLOGY");
    }

    @Test
    @DisplayName("Asking for one of the caller's departments reads that department alone")
    void narrowsToOneOwnDepartment() {
        when(inpatientRepository.findQueueRows(any(), anyString(), any())).thenReturn(Page.empty(PAGE));

        service.listWaitingQueue(nurseOf("DEP_INPATIENT", "DEP_CARDIOLOGY"), "DEP_CARDIOLOGY", PAGE);

        assertThat(departmentsQueried()).containsExactly("DEP_CARDIOLOGY");
    }

    @Test
    @DisplayName("Asking for a department of someone else is refused with ENC_005 and traced, and nothing is read")
    void refusesAForeignDepartment() {
        assertThatThrownBy(() -> service.listWaitingQueue(nurseOf("DEP_INPATIENT"), "DEP_CARDIOLOGY", PAGE))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ENC_005"));

        verify(inpatientRepository, never()).findQueueRows(any(), anyString(), any());
        verify(audit).recordRefusal(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW),
                eq(AuditConstants.ENTITY_INPATIENT_QUEUE), eq(null), anyString());
    }

    @Test
    @DisplayName("A caller who works in no department gets an empty page and nothing is read or traced")
    void callerWithoutDepartments() {
        Page<InpatientQueueItemResponse> noDepartmentList = service.listWaitingQueue(
                new Caller("usr_nurse", "NURSE", List.of()), null, PAGE);
        Page<InpatientQueueItemResponse> nullDepartmentList = service.listWaitingQueue(
                new Caller("usr_nurse", "NURSE", null), null, PAGE);

        assertThat(noDepartmentList.getContent()).isEmpty();
        assertThat(nullDepartmentList.getContent()).isEmpty();
        verifyNoInteractions(inpatientRepository, audit);
    }

    @Test
    @DisplayName("Every read is traced with the departments and the number of rows, never with a patient")
    void readIsTracedWithoutPatients() {
        when(inpatientRepository.findQueueRows(any(), anyString(), any())).thenReturn(
                new PageImpl<>(List.of(row("BA-26-0001", "DEP_INPATIENT", NOW), row("BA-26-0002", "DEP_INPATIENT", NOW)),
                        PAGE, 2));

        service.listWaitingQueue(nurseOf("DEP_INPATIENT"), null, PAGE);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW),
                eq(AuditConstants.ENTITY_INPATIENT_QUEUE), eq(null), diff.capture());
        assertThat(diff.getValue()).contains("DEP_INPATIENT", "2")
                .doesNotContain("Nguyễn Văn An").doesNotContain("BA-26-0001");
    }

    private static Caller nurseOf(String... departments) {
        return new Caller("usr_nurse", "NURSE", List.of(departments));
    }

    private static InpatientQueueRow row(String inpatientId, String departmentCode, Instant indicatedAt) {
        return new InpatientQueueRow(inpatientId, "BN-26-0901", "Nguyễn Văn An", departmentCode, "Khoa Nội tổng hợp",
                "Viêm phổi cộng đồng", "J18", "NV-26-0005", "BS. Lê Thu Hà", indicatedAt);
    }

    @SuppressWarnings("unchecked")
    private Set<String> departmentsQueried() {
        ArgumentCaptor<Collection<String>> departments = ArgumentCaptor.forClass(Collection.class);
        verify(inpatientRepository).findQueueRows(departments.capture(), eq("INITIALIZED"), eq(PAGE));
        return Set.copyOf(departments.getValue());
    }
}
