package com.hpms.service.auth.impl;

import com.hpms.dto.response.auth.CurrentAccountResponse;
import com.hpms.dto.response.auth.CurrentAccountResponse.DepartmentInfo;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.StaffDepartmentRow;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CurrentAccountServiceImplTest {

    private static final String USER_ID = "usr_test_001";

    @Mock private UserAccountRepository userRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private PatientRepository patientRepository;

    private CurrentAccountServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CurrentAccountServiceImpl(userRepository, medicalStaffRepository, patientRepository);
    }

    private UserAccount account(String role, boolean mfaEnrolled) {
        UserAccount user = UserAccount.builder().userId(USER_ID).username("user_test").role(role)
                .mfaEnrolled(mfaEnrolled).build();
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        return user;
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("A staff member should get their name and every department with its name")
    void staff() {
        account("NURSE", true);
        when(medicalStaffRepository.findFullNameByAccountId(USER_ID)).thenReturn(Optional.of("Lê Thị Hoa"));
        when(medicalStaffRepository.findDepartmentsByAccountId(USER_ID)).thenReturn(List.of(
                new StaffDepartmentRow("HSTC", "Khoa Hồi sức tích cực"),
                new StaffDepartmentRow("NOI", "Khoa Nội tổng quát")));

        CurrentAccountResponse response = service.describe(USER_ID);

        assertThat(response).isEqualTo(new CurrentAccountResponse("user_test", "Lê Thị Hoa", "NURSE", List.of(
                new DepartmentInfo("HSTC", "Khoa Hồi sức tích cực"),
                new DepartmentInfo("NOI", "Khoa Nội tổng quát")), true));
        verify(patientRepository, never()).findByUser_UserId(anyString());
    }

    @Test
    @DisplayName("A patient should get their own name and no department")
    void patient() {
        account("PATIENT", false);
        Patient patient = new Patient();
        patient.setFullName("Nguyễn Thị Lan");
        when(patientRepository.findByUser_UserId(USER_ID)).thenReturn(Optional.of(patient));

        CurrentAccountResponse response = service.describe(USER_ID);

        assertThat(response).isEqualTo(new CurrentAccountResponse("user_test", "Nguyễn Thị Lan", "PATIENT",
                List.of(), false));
        verify(medicalStaffRepository, never()).findDepartmentsByAccountId(anyString());
    }

    @Test
    @DisplayName("An administrator who is no staff member should get no name and no department")
    void administrator() {
        account("ADMIN", true);
        when(medicalStaffRepository.findFullNameByAccountId(USER_ID)).thenReturn(Optional.empty());
        when(medicalStaffRepository.findDepartmentsByAccountId(USER_ID)).thenReturn(List.of());

        CurrentAccountResponse response = service.describe(USER_ID);

        assertThat(response.fullName()).isNull();
        assertThat(response.departments()).isEmpty();
        assertThat(response.role()).isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("An unknown account should be refused with 401 and a disabled one with 403")
    void unknownOrDisabled() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());
        assertRefusedWith(() -> service.describe(USER_ID), "SYS_008");

        account("DOCTOR", true).setIsActive(false);
        assertRefusedWith(() -> service.describe(USER_ID), "AUTH_003");
    }
}
