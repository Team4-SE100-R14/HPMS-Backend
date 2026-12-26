package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedStatusHistory;
import com.hpms.entity.inpatient.BedUsageHistory;
import com.hpms.entity.inpatient.InpatientRecord;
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
import org.mockito.InOrder;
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
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Moving a patient to another bed: what is stored, who may do it, and every refusal. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BedTransferServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
    private static final Instant ADMITTED_AT = Instant.parse("2026-12-05T08:00:00Z");
    private static final String USER_ID = "usr_nurse";
    private static final String STAFF_ID = "NV-26-0012";
    private static final String INPATIENT_ID = "BA-26-0058";
    private static final String OLD_BED_ID = "Bed-302A";
    private static final String NEW_BED_ID = "Bed-302B";
    private static final String WARD_CODE = "DEP_INPATIENT";
    private static final String REASON = "Bệnh nhân cần phòng yên tĩnh hơn";

    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private BedRepository bedRepository;
    @Mock private BedUsageHistoryRepository usageRepository;
    @Mock private BedStatusHistoryRepository statusHistoryRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private BedEventPublisher bedEvents;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private BedTransferServiceImpl service;
    private Department ward;
    private MedicalStaff nurse;
    private InpatientRecord record;
    private Bed oldBed;
    private Bed newBed;
    private BedUsageHistory oldStay;

    @BeforeEach
    void setUp() {
        ward = Department.builder().departmentCode(WARD_CODE).departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").build();
        nurse = MedicalStaff.builder().staffId(STAFF_ID).fullName("ĐD. Trần Thu").build();
        oldBed = Bed.builder().bedId(OLD_BED_ID).roomNumber("302").department(ward).bedStatus("OCCUPIED").build();
        newBed = Bed.builder().bedId(NEW_BED_ID).roomNumber("302").department(ward).bedStatus("AVAILABLE").build();
        record = InpatientRecord.builder().inpatientId(INPATIENT_ID).admittingDepartment(ward)
                .status("UNDER_TREATMENT").currentBed(oldBed).indicatedAt(ADMITTED_AT)
                .admissionDateTime(ADMITTED_AT).build();
        oldStay = BedUsageHistory.builder().historyId("bu_old").inpatientRecord(record).bed(oldBed)
                .startTime(ADMITTED_AT).build();

        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(STAFF_ID));
        when(medicalStaffRepository.getReferenceById(STAFF_ID)).thenReturn(nurse);
        when(inpatientRepository.findByIdForUpdate(INPATIENT_ID)).thenReturn(Optional.of(record));
        when(bedRepository.findByIdForUpdate(OLD_BED_ID)).thenReturn(Optional.of(oldBed));
        when(bedRepository.findByIdForUpdate(NEW_BED_ID)).thenReturn(Optional.of(newBed));
        when(usageRepository.findOpenByInpatientForUpdate(INPATIENT_ID)).thenReturn(Optional.of(oldStay));
        when(bedRepository.findBedRow(eq(NEW_BED_ID), anyString())).thenReturn(Optional.of(
                new BedRow(NEW_BED_ID, "302", WARD_CODE, "Khoa Nội tổng hợp", "OCCUPIED", INPATIENT_ID, "BN-26-0901",
                        "Nguyễn Văn An", "NV-26-0005", "BS. Lê Thu Hà", "Viêm phổi", ADMITTED_AT, NOW)));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        EncounterAccessPolicy accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, null);
        service = new BedTransferServiceImpl(inpatientRepository, bedRepository, usageRepository,
                new BedStatusChanger(statusHistoryRepository), medicalStaffRepository, accessPolicy, bedEvents, audit,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static Caller callerOf(String... departments) {
        return new Caller(USER_ID, "NURSE", List.of(departments));
    }

    private Idempotent<BedDetailResponse> transfer() {
        return service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, NEW_BED_ID, REASON);
    }

    // ------------------------------------------------------------------
    // What is stored
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The patient is moved: the old stay ends now with its reason, a new one begins, the record follows")
    void movesThePatient() {
        Idempotent<BedDetailResponse> moved = transfer();

        assertThat(moved.replayed()).isFalse();
        assertThat(moved.body().bedId()).isEqualTo(NEW_BED_ID);

        assertThat(oldStay.getEndTime()).isEqualTo(NOW);
        assertThat(oldStay.getReleaseReason()).isEqualTo("BED_TRANSFER");
        assertThat(oldStay.getTransferReason()).isEqualTo(REASON);
        assertThat(oldStay.getReleasedBy()).isSameAs(nurse);

        ArgumentCaptor<BedUsageHistory> newStay = ArgumentCaptor.forClass(BedUsageHistory.class);
        verify(usageRepository).save(newStay.capture());
        assertThat(newStay.getValue().getStartTime()).isEqualTo(NOW);
        assertThat(newStay.getValue().getEndTime()).isNull();
        assertThat(newStay.getValue().getBed()).isSameAs(newBed);
        assertThat(newStay.getValue().getAssignedBy()).isSameAs(nurse);

        assertThat(record.getCurrentBed()).isSameAs(newBed);
        assertThat(record.getStatus()).isEqualTo("UNDER_TREATMENT");
        assertThat(record.getAdmissionDateTime()).isEqualTo(ADMITTED_AT);
    }

    @Test
    @DisplayName("The new bed is taken, the old one goes to maintenance, and both changes are in the history")
    void changesBothBeds() {
        transfer();

        assertThat(newBed.getBedStatus()).isEqualTo("OCCUPIED");
        assertThat(oldBed.getBedStatus()).isEqualTo("MAINTENANCE");
        ArgumentCaptor<BedStatusHistory> history = ArgumentCaptor.forClass(BedStatusHistory.class);
        verify(statusHistoryRepository, times(2)).save(history.capture());
        assertThat(history.getAllValues()).extracting(BedStatusHistory::getNewStatus)
                .containsExactlyInAnyOrder("MAINTENANCE", "OCCUPIED");
        assertThat(history.getAllValues()).allSatisfy(line -> {
            assertThat(line.getChangedByUser()).isSameAs(nurse);
            assertThat(line.getChangedAt()).isEqualTo(NOW);
        });
    }

    @Test
    @DisplayName("Both beds are locked in ascending order of their ids, whichever is the source")
    void locksInOrder() {
        transfer();

        InOrder order = inOrder(bedRepository);
        order.verify(bedRepository).findByIdForUpdate(OLD_BED_ID);
        order.verify(bedRepository).findByIdForUpdate(NEW_BED_ID);

        // The other way round: the patient lies in B and is moved to A, yet A is still locked first.
        Bed source = Bed.builder().bedId("Bed-9").roomNumber("9").department(ward).bedStatus("OCCUPIED").build();
        Bed target = Bed.builder().bedId("Bed-1").roomNumber("1").department(ward).bedStatus("AVAILABLE").build();
        record.setCurrentBed(source);
        oldStay.setBed(source);
        when(bedRepository.findByIdForUpdate("Bed-9")).thenReturn(Optional.of(source));
        when(bedRepository.findByIdForUpdate("Bed-1")).thenReturn(Optional.of(target));
        when(bedRepository.findBedRow(eq("Bed-1"), anyString())).thenReturn(Optional.of(
                new BedRow("Bed-1", "1", WARD_CODE, "Khoa Nội tổng hợp", "OCCUPIED", INPATIENT_ID, "BN-26-0901",
                        "Nguyễn Văn An", "NV-26-0005", "BS. Lê Thu Hà", "Viêm phổi", ADMITTED_AT, NOW)));

        service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, "Bed-1", REASON);

        InOrder reverse = inOrder(bedRepository);
        reverse.verify(bedRepository).findByIdForUpdate("Bed-1");
        reverse.verify(bedRepository).findByIdForUpdate("Bed-9");
    }

    @Test
    @DisplayName("The ward is told about both beds, and the move is traced with codes only")
    void tellsAndTraces() {
        transfer();

        verify(bedEvents).bedChanged(OLD_BED_ID);
        verify(bedEvents).bedChanged(NEW_BED_ID);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_UPDATE), eq(AuditConstants.ENTITY_BED_ALLOCATION),
                anyString(), diff.capture());
        assertThat(diff.getValue()).contains(INPATIENT_ID).contains(OLD_BED_ID).contains(NEW_BED_ID)
                .contains(STAFF_ID).doesNotContain("Nguyễn Văn An").doesNotContain(REASON);
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same person asking again for the bed the patient was moved to is a replay and nothing is written")
    void replayChangesNothing() {
        record.setCurrentBed(newBed);
        newBed.setBedStatus("OCCUPIED");
        when(usageRepository.findOpenByInpatient(INPATIENT_ID)).thenReturn(Optional.of(
                BedUsageHistory.builder().historyId("bu_new").inpatientRecord(record).bed(newBed).assignedBy(nurse)
                        .startTime(NOW.minusSeconds(30)).build()));
        when(usageRepository.existsTransferEndedByInpatient(eq(INPATIENT_ID), anyString())).thenReturn(true);
        when(usageRepository.existsTransferEndedFromBed(eq(INPATIENT_ID), eq(OLD_BED_ID), anyString())).thenReturn(true);

        Idempotent<BedDetailResponse> again = transfer();
        assertThat(again.replayed()).isTrue();

        Idempotent<BedDetailResponse> againWithSource =
                service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, OLD_BED_ID, NEW_BED_ID, REASON);
        assertThat(againWithSource.replayed()).isTrue();

        verify(usageRepository, never()).save(any());
        verify(statusHistoryRepository, never()).save(any());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("A stale expected source bed (patient already moved elsewhere) is refused with INP_015 and writes nothing")
    void staleSourceBedIsRefused() {
        Bed thirdBed = Bed.builder().bedId("Bed-302C").roomNumber("302").department(ward).bedStatus("AVAILABLE").build();
        when(bedRepository.findByIdForUpdate("Bed-302C")).thenReturn(Optional.of(thirdBed));
        // Patient was already moved to Bed-302B by another nurse; this caller still thinks they are in Bed-302A.
        record.setCurrentBed(newBed);
        newBed.setBedStatus("OCCUPIED");

        assertRefused(() -> service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, OLD_BED_ID, "Bed-302C", REASON),
                "INP_015");

        verify(usageRepository, never()).save(any());
        verify(statusHistoryRepository, never()).save(any());
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("A matching expected source bed succeeds normally")
    void matchingSourceBedMovesThePatient() {
        Idempotent<BedDetailResponse> moved =
                service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, OLD_BED_ID, NEW_BED_ID, REASON);

        assertThat(moved.replayed()).isFalse();
        assertThat(moved.body().bedId()).isEqualTo(NEW_BED_ID);
        assertThat(record.getCurrentBed()).isSameAs(newBed);
    }

    @Test
    @DisplayName("Asking for the bed the patient was first given, not moved to, is INP_017 and not a replay")
    void firstBedIsNotAReplay() {
        when(usageRepository.findOpenByInpatient(INPATIENT_ID)).thenReturn(Optional.of(
                BedUsageHistory.builder().historyId("bu_old").inpatientRecord(record).bed(oldBed).assignedBy(nurse)
                        .startTime(ADMITTED_AT).build()));

        assertRefused(() -> service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, OLD_BED_ID, REASON), "INP_017");
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A record of another department, or one that does not exist, is INP_006")
    void recordOfAnotherDepartment() {
        assertRefused(() -> service.transferBed(callerOf("DEP_OTHER"), INPATIENT_ID, NEW_BED_ID, REASON), "INP_006");
        when(inpatientRepository.findByIdForUpdate("BA-26-0000")).thenReturn(Optional.empty());
        assertRefused(() -> service.transferBed(callerOf(WARD_CODE), "BA-26-0000", NEW_BED_ID, REASON), "INP_006");
        verify(usageRepository, never()).save(any());
    }

    @Test
    @DisplayName("A patient who is not under treatment is INP_007")
    void notUnderTreatment() {
        record.setStatus("INITIALIZED");
        record.setCurrentBed(null);

        assertRefused(this::transfer, "INP_007");
    }

    @Test
    @DisplayName("A record with no bed, or whose bed or stay no longer agree, is INP_015")
    void sourceNotLinked() {
        record.setCurrentBed(null);
        assertRefused(this::transfer, "INP_015");

        record.setCurrentBed(oldBed);
        when(usageRepository.findOpenByInpatientForUpdate(INPATIENT_ID)).thenReturn(Optional.empty());
        assertRefused(this::transfer, "INP_015");

        when(usageRepository.findOpenByInpatientForUpdate(INPATIENT_ID)).thenReturn(Optional.of(oldStay));
        oldBed.setBedStatus("AVAILABLE");
        assertRefused(this::transfer, "INP_015");
    }

    @Test
    @DisplayName("The same bed is INP_017, and a bed that does not exist is INP_010")
    void sameOrUnknownTarget() {
        assertRefused(() -> service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, OLD_BED_ID, REASON), "INP_017");
        when(bedRepository.findByIdForUpdate("Bed-999")).thenReturn(Optional.empty());
        assertRefused(() -> service.transferBed(callerOf(WARD_CODE), INPATIENT_ID, "Bed-999", REASON), "INP_010");
    }

    @Test
    @DisplayName("A bed of another department is INP_014, and a bed that is not free is INP_012")
    void targetNotAcceptable() {
        Department other = Department.builder().departmentCode("DEP_ICU").departmentName("ICU")
                .departmentType("INPATIENT").build();
        newBed.setDepartment(other);
        assertRefused(this::transfer, "INP_014");

        newBed.setDepartment(ward);
        for (String status : new String[]{"OCCUPIED", "MAINTENANCE"}) {
            newBed.setBedStatus(status);
            assertRefused(this::transfer, "INP_012");
        }
        verify(usageRepository, never()).save(any());
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("A refusal leaves nothing changed and is traced with its code")
    void refusalChangesNothing() {
        newBed.setBedStatus("OCCUPIED");

        assertRefused(this::transfer, "INP_012");

        assertThat(oldStay.getEndTime()).isNull();
        assertThat(record.getCurrentBed()).isSameAs(oldBed);
        assertThat(oldBed.getBedStatus()).isEqualTo("OCCUPIED");
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_UPDATE),
                eq(AuditConstants.ENTITY_BED_ALLOCATION), eq(INPATIENT_ID), diff.capture());
        assertThat(diff.getValue()).contains("INP_012");
    }

    @Test
    @DisplayName("When a unique index is the last guard, the answer is INP_012")
    void indexIsTheLastGuard() {
        when(usageRepository.save(any())).thenThrow(new DataIntegrityViolationException("uq_bed_usage_one_open_per_bed"));

        assertRefused(this::transfer, "INP_012");
        verify(bedEvents, never()).bedChanged(anyString());
    }

    private static void assertRefused(Runnable action, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }
}
