package com.hpms.service.account.impl;

import com.hpms.dto.request.account.CreateStaffAccountRequest;
import com.hpms.dto.request.account.UpdateStaffAccountRequest;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.StaffDepartmentRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.account.AccountAdministration;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.password.TemporaryPasswordGenerator;
import com.hpms.service.security.pii.PiiProtector;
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
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Staff profile concurrency lock, DB audit PII sanitization, and constraint error mapping (PO-01, PO-04, PO-05). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StaffAccountServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-20T09:00:00Z");
    private static final String STAFF_ID = "NV-26-0001";
    private static final String ACTOR = "usr_admin";

    @Mock private UserAccountRepository userRepository;
    @Mock private MedicalStaffRepository staffRepository;
    @Mock private StaffDepartmentRepository staffDepartmentRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private PiiProtector protector;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private TemporaryPasswordGenerator passwordGenerator;
    @Mock private AccountAdministration administration;
    @Mock private AccountAuditRecorder audit;

    private StaffAccountServiceImpl service;
    private MedicalStaff staff;

    @BeforeEach
    void setUp() {
        service = new StaffAccountServiceImpl(
                userRepository, staffRepository, staffDepartmentRepository, departmentRepository,
                codeGenerator, protector, passwordEncoder, passwordGenerator, administration, audit,
                Clock.fixed(NOW, ZoneOffset.UTC));
        staff = MedicalStaff.builder()
                .staffId(STAFF_ID)
                .account(UserAccount.builder().userId("usr_staff").isActive(true).build())
                .fullName("Nguyễn Văn Cũ")
                .dateOfBirth(LocalDate.of(1990, 1, 15))
                .gender("MALE")
                .address("123 Đường Cũ")
                .role("DOCTOR")
                .build();
        when(staffRepository.findByIdForUpdate(STAFF_ID)).thenReturn(Optional.of(staff));
        when(staffDepartmentRepository.findByStaff_StaffIdIn(any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("Update locks the staff row FOR UPDATE (PO-01) and never stores raw fullName/dateOfBirth in audit diff (PO-04)")
    void locksRowAndSanitizesPiiInAuditDiff() {
        UpdateStaffAccountRequest request = new UpdateStaffAccountRequest(
                "Trần Thị Mới", LocalDate.of(1992, 5, 20), null, null, null, null, null);

        service.update(STAFF_ID, request, ACTOR);

        verify(staffRepository).findByIdForUpdate(STAFF_ID);
        ArgumentCaptor<String> diffCaptor = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(ACTOR), anyString(), anyString(), eq(STAFF_ID), diffCaptor.capture());
        String diff = diffCaptor.getValue();
        assertThat(diff).contains("fullName").contains("dateOfBirth")
                .doesNotContain("Nguyễn Văn Cũ")
                .doesNotContain("Trần Thị Mới")
                .doesNotContain("1990-01-15")
                .doesNotContain("1992-05-20");
    }

    @Test
    @DisplayName("Non-unique DataIntegrityViolationException (e.g. value too long) is NOT mapped to duplicate phone/CCCD 409 (PO-05)")
    void nonUniqueDataIntegrityErrorIsNotMisreportedAsDuplicatePhoneOrCccd() {
        when(staffRepository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("ERROR: value too long for type character varying(500)"));

        UpdateStaffAccountRequest request = new UpdateStaffAccountRequest(
                null, null, null, null, null, "Địa chỉ rất dài", null);

        assertThatThrownBy(() -> service.update(STAFF_ID, request, ACTOR))
                .isInstanceOf(DataIntegrityViolationException.class)
                .isNotInstanceOf(AppException.class);
    }

    @Test
    @DisplayName("Phone/CCCD unique constraint violation still maps cleanly to HTTP 409 RESOURCE_CONFLICT")
    void uniquePhoneViolationMapsToResourceConflict() {
        when(staffRepository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException(
                        "duplicate key value violates unique constraint \"uq_medical_staff_phone_number_hash\""));

        UpdateStaffAccountRequest request = new UpdateStaffAccountRequest(
                null, null, "FEMALE", null, null, null, null);

        assertThatThrownBy(() -> service.update(STAFF_ID, request, ACTOR))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("Số điện thoại hoặc số CCCD");
    }

    @Test
    @DisplayName("Assigning a DOCTOR to a PARACLINICAL department is rejected with ACC_016")
    void rejectsDoctorAssignedToParaclinicalDepartment() {
        Department cls = Department.builder().departmentCode("DEP_PARACLINICAL")
                .departmentName("Khoa Cận lâm sàng").departmentType("PARACLINICAL").isActive(true).build();
        when(departmentRepository.findAllById(any())).thenReturn(List.of(cls));

        UpdateStaffAccountRequest request = new UpdateStaffAccountRequest(
                null, null, null, null, null, null, List.of("DEP_PARACLINICAL"));

        assertThatThrownBy(() -> service.update(STAFF_ID, request, ACTOR))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ACC_016"));
    }

    @Test
    @DisplayName("Creating a PARACLINICAL_TECHNICIAN in a clinical department is rejected with ACC_016")
    void rejectsTechnicianCreatedInClinicalDepartment() {
        Department inpatient = Department.builder().departmentCode("DEP_INPATIENT")
                .departmentName("Khoa Nội").departmentType("INPATIENT").isActive(true).build();
        when(departmentRepository.findAllById(any())).thenReturn(List.of(inpatient));

        CreateStaffAccountRequest request = new CreateStaffAccountRequest(
                "KTV Test", LocalDate.of(1993, 3, 25), "MALE", "0901234567", null,
                "123 Đường A", "PARACLINICAL_TECHNICIAN", List.of("DEP_INPATIENT"));

        assertThatThrownBy(() -> service.create(request, ACTOR))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ACC_016"));
    }
}
