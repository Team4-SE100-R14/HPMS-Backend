package com.hpms.service.department.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.department.AdminBedResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.inpatient.Bed;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminBedServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-23T04:00:00Z");
    private static final String ADMIN_ID = "usr_admin_001";

    @Mock private BedRepository bedRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private AdminBedServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        service = new AdminBedServiceImpl(bedRepository, departmentRepository, audit,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
        when(bedRepository.save(any(Bed.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("Create bed succeeds for an active department with hasBeds=true")
    void createBedSucceeds() {
        Department ward = Department.builder()
                .departmentCode("DEP_CARDIO")
                .departmentName("Khoa Tim mạch")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_CARDIO")).thenReturn(Optional.of(ward));
        when(bedRepository.existsById("Bed-401A")).thenReturn(false);

        AdminBedResponse created = service.createBed(new CreateBedRequest("Bed-401A", "401", "DEP_CARDIO"), ADMIN_ID);

        assertThat(created.bedId()).isEqualTo("Bed-401A");
        assertThat(created.roomNumber()).isEqualTo("401");
        assertThat(created.departmentCode()).isEqualTo("DEP_CARDIO");
        assertThat(created.bedStatus()).isEqualTo("AVAILABLE");
        verify(audit).record(eq(ADMIN_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_BED_BOARD), eq("Bed-401A"), anyString());
    }

    @Test
    @DisplayName("Create bed is refused with DEP_007 when department has hasBeds=false")
    void createBedRefusedWhenHasBedsFalse() {
        Department lab = Department.builder()
                .departmentCode("DEP_LABORATORY")
                .departmentName("Khoa Xét nghiệm")
                .departmentType("PARACLINICAL")
                .hasBeds(false)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_LABORATORY")).thenReturn(Optional.of(lab));

        assertThatThrownBy(() -> service.createBed(new CreateBedRequest("Bed-LAB1", "L01", "DEP_LABORATORY"), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_007"));
        verify(bedRepository, never()).save(any());
        verify(audit).recordRefusal(eq(ADMIN_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_BED_BOARD), eq("Bed-LAB1"), anyString());
    }

    @Test
    @DisplayName("Create bed is refused with DEP_008 when department is inactive")
    void createBedRefusedWhenDepartmentInactive() {
        Department inactive = Department.builder()
                .departmentCode("DEP_OLD")
                .departmentName("Khoa Cũ")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(false)
                .build();
        when(departmentRepository.findById("DEP_OLD")).thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> service.createBed(new CreateBedRequest("Bed-OLD1", "101", "DEP_OLD"), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_008"));
        verify(bedRepository, never()).save(any());
    }

    @Test
    @DisplayName("Create bed is refused with DEP_009 when bedId already exists")
    void createBedRefusedWhenDuplicateId() {
        Department ward = Department.builder()
                .departmentCode("DEP_INPATIENT")
                .departmentName("Khoa Nội trú")
                .departmentType("INPATIENT")
                .hasBeds(true)
                .isActive(true)
                .build();
        when(departmentRepository.findById("DEP_INPATIENT")).thenReturn(Optional.of(ward));
        when(bedRepository.existsById("Bed-302A")).thenReturn(true);

        assertThatThrownBy(() -> service.createBed(new CreateBedRequest("Bed-302A", "302", "DEP_INPATIENT"), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_009"));
        verify(bedRepository, never()).save(any());
    }
}
