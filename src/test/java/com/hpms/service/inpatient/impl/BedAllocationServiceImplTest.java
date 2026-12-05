package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedStatusHistory;
import com.hpms.entity.inpatient.BedUsageHistory;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.enums.BedCardStatus;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRow;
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

/** Giving a waiting patient a bed: what is stored, who may do it, and every refusal. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BedAllocationServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");
    private static final Instant INDICATED_AT = Instant.parse("2026-12-05T06:30:00Z");
    private static final String USER_ID = "usr_nurse";
    private static final String STAFF_ID = "NV-26-0012";
    private static final String INPATIENT_ID = "BA-26-0058";
    private static final String BED_ID = "Bed-302A";
    private static final String WARD_CODE = "DEP_INPATIENT";

    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private BedRepository bedRepository;
    @Mock private BedUsageHistoryRepository usageRepository;
    @Mock private BedStatusHistoryRepository statusHistoryRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private BedEventPublisher bedEvents;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private BedAllocationServiceImpl service;
    private Department ward;
    private MedicalStaff nurse;
    private InpatientRecord waitingRecord;
    private Bed freeBed;

    @BeforeEach
    void setUp() {
        ward = Department.builder().departmentCode(WARD_CODE).departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").build();
        nurse = MedicalStaff.builder().staffId(STAFF_ID).fullName("ĐD. Trần Thu").build();
        waitingRecord = InpatientRecord.builder().inpatientId(INPATIENT_ID).admittingDepartment(ward)
                .status("INITIALIZED").indicatedAt(INDICATED_AT).build();
        freeBed = Bed.builder().bedId(BED_ID).roomNumber("302").department(ward).bedStatus("AVAILABLE").build();

        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(STAFF_ID));
        when(medicalStaffRepository.getReferenceById(STAFF_ID)).thenReturn(nurse);
        when(inpatientRepository.findByIdForUpdate(INPATIENT_ID)).thenReturn(Optional.of(waitingRecord));
        when(inpatientRepository.findById(INPATIENT_ID)).thenReturn(Optional.of(waitingRecord));
        when(bedRepository.findByIdForUpdate(BED_ID)).thenReturn(Optional.of(freeBed));
        when(bedRepository.findBedRow(eq(BED_ID), anyString())).thenReturn(Optional.of(takenRow()));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        EncounterAccessPolicy accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, null);
        service = new BedAllocationServiceImpl(inpatientRepository, bedRepository, usageRepository,
                new BedStatusChanger(statusHistoryRepository), medicalStaffRepository, accessPolicy, bedEvents, audit,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static Caller nurseOf(String... departments) {
        return new Caller(USER_ID, "NURSE", List.of(departments));
    }

    private static BedRow takenRow() {
        return new BedRow(BED_ID, "302", WARD_CODE, "Khoa Nội tổng hợp", "OCCUPIED", INPATIENT_ID, "BN-26-0901",
                "Nguyễn Văn An", "NV-26-0005", "BS. Lê Thu Hà", "Viêm phổi", NOW, NOW);
    }

    private static BedRow freeRow(String bedId, String status) {
        return new BedRow(bedId, "302", WARD_CODE, "Khoa Nội tổng hợp", status, null, null, null, null, null, null,
                null, null);
    }

    // ------------------------------------------------------------------
    // What is stored
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The bed is given: a stay begins now, the bed is taken, the patient is under treatment and admitted")
    void givesTheBed() {
        Idempotent<BedDetailResponse> given = service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID);

        assertThat(given.replayed()).isFalse();
        assertThat(given.body().bedId()).isEqualTo(BED_ID);

        ArgumentCaptor<BedUsageHistory> stay = ArgumentCaptor.forClass(BedUsageHistory.class);
        verify(usageRepository).save(stay.capture());
        assertThat(stay.getValue().getStartTime()).isEqualTo(NOW);
        assertThat(stay.getValue().getEndTime()).isNull();
        assertThat(stay.getValue().getAssignedBy()).isSameAs(nurse);
        assertThat(stay.getValue().getBed()).isSameAs(freeBed);
        assertThat(stay.getValue().getInpatientRecord()).isSameAs(waitingRecord);

        assertThat(freeBed.getBedStatus()).isEqualTo("OCCUPIED");
        assertThat(waitingRecord.getStatus()).isEqualTo("UNDER_TREATMENT");
        assertThat(waitingRecord.getCurrentBed()).isSameAs(freeBed);
        assertThat(waitingRecord.getAdmissionDateTime()).isEqualTo(NOW);
        assertThat(waitingRecord.getIndicatedAt()).isEqualTo(INDICATED_AT);
    }

    @Test
    @DisplayName("The history of the bed says who took it from which status, and the add is traced with codes only")
    void tracesTheChange() {
        service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID);

        ArgumentCaptor<BedStatusHistory> history = ArgumentCaptor.forClass(BedStatusHistory.class);
        verify(statusHistoryRepository).save(history.capture());
        assertThat(history.getValue().getOldStatus()).isEqualTo("AVAILABLE");
        assertThat(history.getValue().getNewStatus()).isEqualTo("OCCUPIED");
        assertThat(history.getValue().getChangedByUser()).isSameAs(nurse);
        assertThat(history.getValue().getChangedAt()).isEqualTo(NOW);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_ADD), eq(AuditConstants.ENTITY_BED_ALLOCATION),
                anyString(), diff.capture());
        assertThat(diff.getValue()).contains(INPATIENT_ID).contains(BED_ID).contains(STAFF_ID)
                .doesNotContain("Nguyễn Văn An");
    }

    @Test
    @DisplayName("The boards are told about the bed once, by the publisher that waits for the commit")
    void tellsTheBoards() {
        service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID);

        verify(bedEvents).bedChanged(BED_ID);
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same person asking again for the bed the patient has is answered as a replay and nothing is written")
    void replayChangesNothing() {
        waitingRecord.setStatus("UNDER_TREATMENT");
        waitingRecord.setCurrentBed(freeBed);
        freeBed.setBedStatus("OCCUPIED");
        when(usageRepository.findOpenByInpatient(INPATIENT_ID)).thenReturn(Optional.of(
                BedUsageHistory.builder().historyId("bu_1").inpatientRecord(waitingRecord).bed(freeBed)
                        .assignedBy(nurse).startTime(NOW.minusSeconds(60)).build()));

        Idempotent<BedDetailResponse> again = service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID);

        assertThat(again.replayed()).isTrue();
        verify(usageRepository, never()).save(any());
        verify(statusHistoryRepository, never()).save(any());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("Another person asking for the bed a patient was given by someone else is refused with INP_013")
    void anotherPersonIsNotAReplay() {
        MedicalStaff someoneElse = MedicalStaff.builder().staffId("NV-26-0099").build();
        waitingRecord.setStatus("UNDER_TREATMENT");
        waitingRecord.setCurrentBed(freeBed);
        freeBed.setBedStatus("OCCUPIED");
        when(usageRepository.findOpenByInpatient(INPATIENT_ID)).thenReturn(Optional.of(
                BedUsageHistory.builder().historyId("bu_1").assignedBy(someoneElse).build()));

        assertThatThrownBy(() -> service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_013"));
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A record that does not exist, or belongs to another department, is INP_006 and is traced")
    void recordOfAnotherDepartment() {
        assertRefused(() -> service.allocateBed(nurseOf("DEP_OTHER"), INPATIENT_ID, BED_ID), "INP_006");

        when(inpatientRepository.findByIdForUpdate("BA-NONE")).thenReturn(Optional.empty());
        assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE), "BA-NONE", BED_ID), "INP_006");
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_BED_ALLOCATION), eq(INPATIENT_ID), anyString());
    }

    @Test
    @DisplayName("A bed that does not exist is INP_010")
    void unknownBed() {
        when(bedRepository.findByIdForUpdate("Bed-NONE")).thenReturn(Optional.empty());

        assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, "Bed-NONE"), "INP_010");
    }

    @Test
    @DisplayName("A patient who already has a bed, or was discharged, is INP_013")
    void recordNotWaiting() {
        for (String status : new String[]{"UNDER_TREATMENT", "DISCHARGED"}) {
            waitingRecord.setStatus(status);
            assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID), "INP_013");
        }
        waitingRecord.setStatus("INITIALIZED");
        waitingRecord.setCurrentBed(Bed.builder().bedId("Bed-302B").build());
        assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID), "INP_013");
        verify(usageRepository, never()).save(any());
    }

    @Test
    @DisplayName("A bed of another department than the one that treats the patient is INP_014")
    void bedOfAnotherDepartment() {
        Department other = Department.builder().departmentCode("DEP_SURGERY").departmentType("INPATIENT").build();
        freeBed.setDepartment(other);

        assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE, "DEP_SURGERY"), INPATIENT_ID, BED_ID), "INP_014");
    }

    @Test
    @DisplayName("A bed that is in use, under maintenance or waiting for disinfection is INP_012")
    void bedNotFree() {
        for (String status : new String[]{"OCCUPIED", "MAINTENANCE", "PENDING_DISINFECTION"}) {
            freeBed.setBedStatus(status);
            assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID), "INP_012");
        }
        verify(usageRepository, never()).save(any());
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("When a unique index refuses what the locks let through, the answer is a 409 and not a 500")
    void indexIsTheLastGuard() {
        doThrow(new DataIntegrityViolationException("duplicate",
                new RuntimeException("violates unique constraint \"uq_bed_usage_one_open_per_bed\"")))
                .when(usageRepository).save(any());
        assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID), "INP_012");

        doThrow(new DataIntegrityViolationException("duplicate",
                new RuntimeException("violates unique constraint \"uq_bed_usage_one_open_per_inpatient\"")))
                .when(usageRepository).save(any());
        assertRefused(() -> service.allocateBed(nurseOf(WARD_CODE), INPATIENT_ID, BED_ID), "INP_013");
    }

    // ------------------------------------------------------------------
    // The free beds
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Only the free beds of the department that treats the patient are offered, as cards without a patient")
    void listsFreeBedsOnly() {
        when(bedRepository.findBedRows(any(), anyString())).thenReturn(List.of(freeRow("Bed-302A", "AVAILABLE"),
                freeRow("Bed-302B", "OCCUPIED"), freeRow("Bed-303A", "MAINTENANCE"),
                freeRow("Bed-303B", "PENDING_DISINFECTION"), freeRow("Bed-304A", "AVAILABLE")));

        List<BedCardResponse> beds = service.listAvailableBeds(nurseOf(WARD_CODE), INPATIENT_ID);

        assertThat(beds).extracting(BedCardResponse::bedId).containsExactly("Bed-302A", "Bed-304A");
        assertThat(beds).allSatisfy(card -> {
            assertThat(card.cardStatus()).isEqualTo(BedCardStatus.EMPTY);
            assertThat(card.inpatientId()).isNull();
        });
    }

    @Test
    @DisplayName("No free bed is an empty list, and a record of another department is INP_006")
    void noFreeBedAndForeignRecord() {
        when(bedRepository.findBedRows(any(), anyString())).thenReturn(List.of(freeRow("Bed-302B", "OCCUPIED")));

        assertThat(service.listAvailableBeds(nurseOf(WARD_CODE), INPATIENT_ID)).isEmpty();
        assertRefused(() -> service.listAvailableBeds(nurseOf("DEP_OTHER"), INPATIENT_ID), "INP_006");
    }

    private static void assertRefused(Runnable action, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }
}
