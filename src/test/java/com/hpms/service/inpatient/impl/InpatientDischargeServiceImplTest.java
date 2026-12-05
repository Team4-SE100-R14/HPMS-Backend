package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.inpatient.DischargeRequest;
import com.hpms.dto.response.inpatient.DischargeResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedStatusHistory;
import com.hpms.entity.inpatient.BedUsageHistory;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedStatusHistoryRepository;
import com.hpms.repository.inpatient.BedUsageHistoryRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.inpatient.BedEventPublisher;
import com.hpms.service.inpatient.BedStatusChanger;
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
import org.springframework.dao.DataIntegrityViolationException;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Discharging a patient: what is stored, who may do it, and every refusal. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InpatientDischargeServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-09T03:20:00Z");
    private static final Instant ADMITTED_AT = Instant.parse("2026-12-05T08:00:00Z");
    private static final String USER_ID = "usr_doctor";
    private static final String DOCTOR_ID = "NV-26-0005";
    private static final String INPATIENT_ID = "BA-26-0058";
    private static final String BED_ID = "Bed-302A";
    private static final String WARD_CODE = "DEP_INPATIENT";

    private static final DischargeRequest REQUEST = new DischargeRequest(
            "Viêm phổi đã đáp ứng kháng sinh, hết sốt 3 ngày.",
            "Tỉnh táo, SpO2 97% khí trời, ăn uống được.",
            "Uống đủ kháng sinh 5 ngày, tái khám sau 1 tuần.");

    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private BedRepository bedRepository;
    @Mock private BedUsageHistoryRepository usageRepository;
    @Mock private BedStatusHistoryRepository statusHistoryRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private BedEventPublisher bedEvents;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private InpatientDischargeServiceImpl service;
    private MedicalStaff doctor;
    private InpatientRecord record;
    private Bed bed;
    private BedUsageHistory stay;

    @BeforeEach
    void setUp() {
        Department ward = Department.builder().departmentCode(WARD_CODE).departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").build();
        doctor = MedicalStaff.builder().staffId(DOCTOR_ID).fullName("BS. Lê Thu Hà").build();
        bed = Bed.builder().bedId(BED_ID).roomNumber("302").department(ward).bedStatus("OCCUPIED").build();
        record = InpatientRecord.builder().inpatientId(INPATIENT_ID).admittingDepartment(ward)
                .attendingDoctor(doctor).status("UNDER_TREATMENT").currentBed(bed).indicatedAt(ADMITTED_AT)
                .admissionDateTime(ADMITTED_AT).build();
        stay = BedUsageHistory.builder().historyId("bu_1").inpatientRecord(record).bed(bed).startTime(ADMITTED_AT)
                .build();

        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(DOCTOR_ID));
        when(medicalStaffRepository.getReferenceById(DOCTOR_ID)).thenReturn(doctor);
        when(inpatientRepository.findByIdForUpdate(INPATIENT_ID)).thenReturn(Optional.of(record));
        when(bedRepository.findByIdForUpdate(BED_ID)).thenReturn(Optional.of(bed));
        when(usageRepository.findOpenByInpatientForUpdate(INPATIENT_ID)).thenReturn(Optional.of(stay));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        EncounterAccessPolicy accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, null);
        service = new InpatientDischargeServiceImpl(inpatientRepository, bedRepository, usageRepository,
                new BedStatusChanger(statusHistoryRepository), medicalStaffRepository, accessPolicy, bedEvents, audit,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static Caller doctorOf(String... departments) {
        return new Caller(USER_ID, "DOCTOR", List.of(departments));
    }

    private Idempotent<DischargeResponse> discharge() {
        return service.discharge(doctorOf(WARD_CODE), INPATIENT_ID, REQUEST);
    }

    // ------------------------------------------------------------------
    // What is stored
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The patient is discharged: record closed and locked now, texts kept, bed link dropped")
    void closesTheRecord() {
        Idempotent<DischargeResponse> result = discharge();

        assertThat(result.replayed()).isFalse();
        assertThat(record.getStatus()).isEqualTo("DISCHARGED");
        assertThat(record.getDischargeDateTime()).isEqualTo(NOW);
        assertThat(record.getLockedAt()).isEqualTo(NOW);
        assertThat(record.getAdmissionDateTime()).isEqualTo(ADMITTED_AT);
        assertThat(record.getDischargeConclusion()).isEqualTo(REQUEST.conclusion());
        assertThat(record.getDischargeCondition()).isEqualTo(REQUEST.dischargeCondition());
        assertThat(record.getFollowUpInstructions()).isEqualTo(REQUEST.followUpInstructions());
        assertThat(record.getCurrentBed()).isNull();
        assertThat(result.body().status()).isEqualTo("DISCHARGED");
        assertThat(result.body().releasedBed().bedId()).isEqualTo(BED_ID);
        assertThat(result.body().releasedBed().bedStatus().name()).isEqualTo("MAINTENANCE");
    }

    @Test
    @DisplayName("The stay ends now with the reason DISCHARGE and the doctor; the bed goes to maintenance with history")
    void endsTheStayAndFreesTheBed() {
        discharge();

        assertThat(stay.getEndTime()).isEqualTo(NOW);
        assertThat(stay.getReleaseReason()).isEqualTo("DISCHARGE");
        assertThat(stay.getReleasedBy()).isSameAs(doctor);
        assertThat(bed.getBedStatus()).isEqualTo("MAINTENANCE");
        ArgumentCaptor<BedStatusHistory> history = ArgumentCaptor.forClass(BedStatusHistory.class);
        verify(statusHistoryRepository).save(history.capture());
        assertThat(history.getValue().getOldStatus()).isEqualTo("OCCUPIED");
        assertThat(history.getValue().getNewStatus()).isEqualTo("MAINTENANCE");
        assertThat(history.getValue().getChangedByUser()).isSameAs(doctor);
    }

    @Test
    @DisplayName("The ward is told once, and the trace holds codes and statuses but none of the texts")
    void tellsAndTraces() {
        discharge();

        verify(bedEvents).bedChanged(BED_ID);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_UPDATE), eq(AuditConstants.ENTITY_INPATIENT),
                eq(INPATIENT_ID), diff.capture());
        assertThat(diff.getValue()).contains("UNDER_TREATMENT").contains("DISCHARGED").contains(BED_ID)
                .contains(DOCTOR_ID).doesNotContain("Viêm phổi").doesNotContain("SpO2");
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same texts for a record already discharged are a replay: nothing written, nothing sent")
    void replayChangesNothing() {
        discharge();
        org.mockito.Mockito.clearInvocations(usageRepository, statusHistoryRepository, audit, bedEvents);

        Idempotent<DischargeResponse> again = discharge();

        assertThat(again.replayed()).isTrue();
        assertThat(again.body().status()).isEqualTo("DISCHARGED");
        verify(statusHistoryRepository, never()).save(any());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("Other texts for a record already discharged are INP_007")
    void otherTextsAreRefused() {
        discharge();

        assertRefused(() -> service.discharge(doctorOf(WARD_CODE), INPATIENT_ID,
                new DischargeRequest("Kết luận khác hẳn lần trước.", REQUEST.dischargeCondition(),
                        REQUEST.followUpInstructions())), "INP_007");
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A doctor who is not in charge is INP_008, and a record of another department is INP_006")
    void whoMayDischarge() {
        MedicalStaff other = MedicalStaff.builder().staffId("NV-26-0099").build();
        record.setAttendingDoctor(other);
        assertRefused(this::discharge, "INP_008");

        assertRefused(() -> service.discharge(doctorOf("DEP_OTHER"), INPATIENT_ID, REQUEST), "INP_006");
        when(inpatientRepository.findByIdForUpdate("BA-26-0000")).thenReturn(Optional.empty());
        assertRefused(() -> service.discharge(doctorOf(WARD_CODE), "BA-26-0000", REQUEST), "INP_006");
        assertThat(record.getStatus()).isEqualTo("UNDER_TREATMENT");
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("The doctor in charge is let in even from another department, a record of another doctor is not")
    void doctorInChargeSeesTheRecord() {
        Idempotent<DischargeResponse> result = service.discharge(doctorOf("DEP_OTHER"), INPATIENT_ID, REQUEST);

        assertThat(result.replayed()).isFalse();
    }

    @Test
    @DisplayName("A record waiting for a bed is INP_007")
    void notUnderTreatment() {
        record.setStatus("INITIALIZED");
        record.setCurrentBed(null);

        assertRefused(this::discharge, "INP_007");
    }

    @Test
    @DisplayName("A record whose bed, stay or bed status no longer agree is INP_015 and nothing changes")
    void recordAndBedDisagree() {
        record.setCurrentBed(null);
        assertRefused(this::discharge, "INP_015");

        record.setCurrentBed(bed);
        when(usageRepository.findOpenByInpatientForUpdate(INPATIENT_ID)).thenReturn(Optional.empty());
        assertRefused(this::discharge, "INP_015");

        when(usageRepository.findOpenByInpatientForUpdate(INPATIENT_ID)).thenReturn(Optional.of(stay));
        bed.setBedStatus("AVAILABLE");
        assertRefused(this::discharge, "INP_015");

        assertThat(record.getStatus()).isEqualTo("UNDER_TREATMENT");
        assertThat(stay.getEndTime()).isNull();
    }

    @Test
    @DisplayName("A refusal is traced with its code; a database refusal is INP_015 and nothing is sent")
    void refusalsAreTraced() {
        record.setStatus("INITIALIZED");
        assertRefused(this::discharge, "INP_007");
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_UPDATE),
                eq(AuditConstants.ENTITY_INPATIENT), eq(INPATIENT_ID), diff.capture());
        assertThat(diff.getValue()).contains("INP_007");

        record.setStatus("UNDER_TREATMENT");
        doThrow(new DataIntegrityViolationException("locked")).when(inpatientRepository).flush();
        assertRefused(this::discharge, "INP_015");
        verify(bedEvents, never()).bedChanged(anyString());
    }

    private static void assertRefused(Runnable action, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }
}
