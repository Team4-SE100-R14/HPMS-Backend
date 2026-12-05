package com.hpms.service.inpatient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedStatusHistory;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.repository.inpatient.BedStatusHistoryRepository;
import com.hpms.repository.inpatient.BedUsageHistoryRepository;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Confirming that a bed is ready again: what is stored, who may do it, and every refusal. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BedReadinessServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T11:00:00Z");
    private static final String USER_ID = "usr_nurse";
    private static final String STAFF_ID = "NV-26-0012";
    private static final String BED_ID = "Bed-302A";
    private static final String WARD_CODE = "DEP_INPATIENT";

    @Mock private BedRepository bedRepository;
    @Mock private BedUsageHistoryRepository usageRepository;
    @Mock private BedStatusHistoryRepository statusHistoryRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private BedEventPublisher bedEvents;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private BedReadinessServiceImpl service;
    private MedicalStaff nurse;
    private Bed bed;

    @BeforeEach
    void setUp() {
        Department ward = Department.builder().departmentCode(WARD_CODE).departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").build();
        nurse = MedicalStaff.builder().staffId(STAFF_ID).fullName("ĐD. Trần Thu").build();
        bed = Bed.builder().bedId(BED_ID).roomNumber("302").department(ward).bedStatus("MAINTENANCE").build();

        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(STAFF_ID));
        when(medicalStaffRepository.getReferenceById(STAFF_ID)).thenReturn(nurse);
        when(bedRepository.findByIdForUpdate(BED_ID)).thenReturn(Optional.of(bed));
        when(bedRepository.findBedRow(eq(BED_ID), anyString())).thenReturn(Optional.of(
                new BedRow(BED_ID, "302", WARD_CODE, "Khoa Nội tổng hợp", "AVAILABLE", null, null, null, null, null,
                        null, null, null)));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        EncounterAccessPolicy accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, null);
        service = new BedReadinessServiceImpl(bedRepository, usageRepository,
                new BedStatusChanger(statusHistoryRepository), medicalStaffRepository, accessPolicy, bedEvents, audit,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static Caller callerOf(String... departments) {
        return new Caller(USER_ID, "NURSE", List.of(departments));
    }

    @Test
    @DisplayName("A bed under maintenance becomes free, with its history, its trace and a frame for the ward")
    void bedBecomesFree() {
        BedDetailResponse ready = service.markReady(callerOf(WARD_CODE), BED_ID);

        assertThat(ready.bedStatus().name()).isEqualTo("AVAILABLE");
        assertThat(bed.getBedStatus()).isEqualTo("AVAILABLE");
        ArgumentCaptor<BedStatusHistory> history = ArgumentCaptor.forClass(BedStatusHistory.class);
        verify(statusHistoryRepository).save(history.capture());
        assertThat(history.getValue().getOldStatus()).isEqualTo("MAINTENANCE");
        assertThat(history.getValue().getNewStatus()).isEqualTo("AVAILABLE");
        assertThat(history.getValue().getChangedByUser()).isSameAs(nurse);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_UPDATE), eq(AuditConstants.ENTITY_BED_BOARD),
                eq(BED_ID), diff.capture());
        assertThat(diff.getValue()).contains("MAINTENANCE").contains("AVAILABLE").contains(STAFF_ID);
        verify(bedEvents).bedChanged(BED_ID);
    }

    @Test
    @DisplayName("A bed waiting for disinfection can be made ready too")
    void disinfectionDone() {
        bed.setBedStatus("PENDING_DISINFECTION");

        service.markReady(callerOf(WARD_CODE), BED_ID);

        assertThat(bed.getBedStatus()).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("A bed that is free, in use, or still holding a patient is INP_016 and nothing is changed")
    void notReadyToBeConfirmed() {
        for (String status : new String[]{"AVAILABLE", "OCCUPIED"}) {
            bed.setBedStatus(status);
            assertRefused(() -> service.markReady(callerOf(WARD_CODE), BED_ID), "INP_016");
        }
        bed.setBedStatus("MAINTENANCE");
        when(usageRepository.existsOpenByBed(BED_ID)).thenReturn(true);
        assertRefused(() -> service.markReady(callerOf(WARD_CODE), BED_ID), "INP_016");

        verify(statusHistoryRepository, never()).save(any());
        verify(bedEvents, never()).bedChanged(anyString());
    }

    @Test
    @DisplayName("A bed of another department is not told apart from one that does not exist: INP_010")
    void foreignOrUnknownBed() {
        assertRefused(() -> service.markReady(callerOf("DEP_OTHER"), BED_ID), "INP_010");
        when(bedRepository.findByIdForUpdate("Bed-999")).thenReturn(Optional.empty());
        assertRefused(() -> service.markReady(callerOf(WARD_CODE), "Bed-999"), "INP_010");

        assertThat(bed.getBedStatus()).isEqualTo("MAINTENANCE");
    }

    @Test
    @DisplayName("A refusal is traced with its code")
    void refusalIsTraced() {
        bed.setBedStatus("OCCUPIED");

        assertRefused(() -> service.markReady(callerOf(WARD_CODE), BED_ID), "INP_016");

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_UPDATE), eq(AuditConstants.ENTITY_BED_BOARD),
                eq(BED_ID), diff.capture());
        assertThat(diff.getValue()).contains("INP_016");
    }

    private static void assertRefused(Runnable action, String code) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }
}
