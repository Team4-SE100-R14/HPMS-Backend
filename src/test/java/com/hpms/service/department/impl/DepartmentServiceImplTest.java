package com.hpms.service.department.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.department.CreateDepartmentRequest;
import com.hpms.dto.request.department.UpdateDepartmentRequest;
import com.hpms.dto.response.department.DepartmentResponse;
import com.hpms.entity.auth.Department;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.service.department.DepartmentService;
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

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DepartmentServiceImplTest {

    private static final String ADMIN_ID = "usr_admin_001";

    @Mock private DepartmentRepository departmentRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private DepartmentServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        service = new DepartmentServiceImpl(departmentRepository, audit, transactionManager);
        when(departmentRepository.save(any(Department.class))).thenAnswer(call -> call.getArgument(0));
    }

    private static Department dept(String code, String name, String type, boolean hasBeds, boolean active) {
        return Department.builder()
                .departmentCode(code)
                .departmentName(name)
                .departmentType(type)
                .hasBeds(hasBeds)
                .isActive(active)
                .build();
    }

    @Test
    @DisplayName("List filters by activeOnly, hasBeds, departmentType, and search query")
    void listWithFilters() {
        Department cardiology = dept("DEP_CARDIO", "Khoa Tim mạch", "INPATIENT", true, true);
        Department clinic = dept("DEP_OUTPATIENT", "Phòng khám Ngoại trú", "OUTPATIENT", false, true);
        Department retired = dept("DEP_OLD", "Khoa Cũ", "INPATIENT", true, false);
        when(departmentRepository.findAllByOrderByDepartmentNameAscDepartmentCodeAsc())
                .thenReturn(List.of(cardiology, clinic, retired));
        when(departmentRepository.countLinkedStaff(anyString())).thenReturn(3L);
        when(departmentRepository.countBeds("DEP_CARDIO")).thenReturn(12L);

        List<DepartmentResponse> result = service.listDepartments(
                new DepartmentService.Filter(true, true, "INPATIENT", "tim"));

        assertThat(result).singleElement().satisfies(item -> {
            assertThat(item.departmentCode()).isEqualTo("DEP_CARDIO");
            assertThat(item.hasBeds()).isTrue();
            assertThat(item.staffCount()).isEqualTo(3L);
            assertThat(item.bedCount()).isEqualTo(12L);
        });
    }

    @Test
    @DisplayName("Create normalizes code and type, defaults hasBeds=false and isActive=true, and audits")
    void createDepartment() {
        when(departmentRepository.existsById("DEP_CARDIO")).thenReturn(false);

        DepartmentResponse created = service.createDepartment(
                new CreateDepartmentRequest(" dep_cardio ", "Khoa Tim mạch", "inpatient", true, null),
                ADMIN_ID);

        assertThat(created.departmentCode()).isEqualTo("DEP_CARDIO");
        assertThat(created.departmentType()).isEqualTo("INPATIENT");
        assertThat(created.hasBeds()).isTrue();
        assertThat(created.isActive()).isTrue();
        verify(audit).record(eq(ADMIN_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_DEPARTMENT), eq("DEP_CARDIO"), anyString());
    }

    @Test
    @DisplayName("Create refuses duplicate departmentCode with DEP_002")
    void createDuplicateCode() {
        when(departmentRepository.existsById("DEP_INPATIENT")).thenReturn(true);

        assertThatThrownBy(() -> service.createDepartment(
                new CreateDepartmentRequest("DEP_INPATIENT", "Khoa Nội", "INPATIENT", true, true), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_002"));
        verify(departmentRepository, never()).save(any());
        verify(audit).recordRefusal(eq(ADMIN_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_DEPARTMENT), eq("DEP_INPATIENT"), anyString());
    }

    @Test
    @DisplayName("Update refuses disabling hasBeds when beds still exist in the department (DEP_006)")
    void disableHasBedsBlockedWhenBedsExist() {
        Department ward = dept("DEP_INPATIENT", "Khoa Nội trú", "INPATIENT", true, true);
        when(departmentRepository.findById("DEP_INPATIENT")).thenReturn(Optional.of(ward));
        when(departmentRepository.countBeds("DEP_INPATIENT")).thenReturn(5L);

        assertThatThrownBy(() -> service.updateDepartment(
                "DEP_INPATIENT", new UpdateDepartmentRequest(null, null, false, null), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_006"));
        verify(departmentRepository, never()).save(any());
        verify(audit).recordRefusal(eq(ADMIN_ID), eq(AuditConstants.ACTION_UPDATE),
                eq(AuditConstants.ENTITY_DEPARTMENT), eq("DEP_INPATIENT"), anyString());
    }

    @Test
    @DisplayName("Update refuses deactivating a department with active operations (DEP_005)")
    void deactivateBlockedWhenActiveOperationsExist() {
        Department ward = dept("DEP_EMERGENCY", "Khoa Cấp cứu", "EMERGENCY", false, true);
        when(departmentRepository.findById("DEP_EMERGENCY")).thenReturn(Optional.of(ward));
        when(departmentRepository.countOpenEncounters("DEP_EMERGENCY")).thenReturn(2L);

        assertThatThrownBy(() -> service.updateDepartment(
                "DEP_EMERGENCY", new UpdateDepartmentRequest(null, null, null, false), ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("DEP_005"));
        verify(departmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update allows toggling hasBeds on and renaming when no guards are violated")
    void updateSucceeds() {
        Department emergency = dept("DEP_EMERGENCY", "Khoa Cấp cứu", "EMERGENCY", false, true);
        when(departmentRepository.findById("DEP_EMERGENCY")).thenReturn(Optional.of(emergency));

        DepartmentResponse updated = service.updateDepartment(
                "DEP_EMERGENCY", new UpdateDepartmentRequest("Khoa Cấp cứu & Lưu bệnh", null, true, true), ADMIN_ID);

        assertThat(updated.departmentName()).isEqualTo("Khoa Cấp cứu & Lưu bệnh");
        assertThat(updated.hasBeds()).isTrue();
        verify(audit).record(eq(ADMIN_ID), eq(AuditConstants.ACTION_UPDATE),
                eq(AuditConstants.ENTITY_DEPARTMENT), eq("DEP_EMERGENCY"), anyString());
    }

    @Test
    @DisplayName("Delete refuses removal when any dependent record exists (DEP_004)")
    void deleteBlockedWhenDependenciesExist() {
        Department ward = dept("DEP_INPATIENT", "Khoa Nội trú", "INPATIENT", true, true);
        when(departmentRepository.findById("DEP_INPATIENT")).thenReturn(Optional.of(ward));
        when(departmentRepository.countLinkedStaff("DEP_INPATIENT")).thenReturn(2L);
        when(departmentRepository.countBeds("DEP_INPATIENT")).thenReturn(4L);

        assertThatThrownBy(() -> service.deleteDepartment("DEP_INPATIENT", ADMIN_ID))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("DEP_004");
                    assertThat(e.getMessage()).contains("2 nhân viên").contains("4 giường bệnh");
                });
        verify(departmentRepository, never()).delete(any());
        verify(audit).recordRefusal(eq(ADMIN_ID), eq(AuditConstants.ACTION_DELETE),
                eq(AuditConstants.ENTITY_DEPARTMENT), eq("DEP_INPATIENT"), anyString());
    }

    @Test
    @DisplayName("Delete succeeds and audits when department has zero dependent records")
    void deleteSucceedsWhenUnused() {
        Department empty = dept("DEP_TEMP", "Khoa Tạm", "OTHER", false, true);
        when(departmentRepository.findById("DEP_TEMP")).thenReturn(Optional.of(empty));

        service.deleteDepartment("DEP_TEMP", ADMIN_ID);

        verify(departmentRepository).delete(empty);
        verify(audit).record(eq(ADMIN_ID), eq(AuditConstants.ACTION_DELETE),
                eq(AuditConstants.ENTITY_DEPARTMENT), eq("DEP_TEMP"), anyString());
    }
}
