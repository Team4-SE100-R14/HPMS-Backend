package com.hpms.service.inpatient.impl;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.InpatientDepartmentResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The choices of the admission form: which departments are offered and which doctors come with one. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InpatientDepartmentServiceImplTest {

    @Mock private DepartmentRepository departmentRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;

    private InpatientDepartmentServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new InpatientDepartmentServiceImpl(departmentRepository, medicalStaffRepository);
    }

    private static Department department(String code, String type, boolean active) {
        return Department.builder().departmentCode(code).departmentName("Khoa " + code)
                .departmentType(type).hasBeds("INPATIENT".equals(type)).isActive(active).build();
    }

    private static MedicalStaff doctor(String staffId, String fullName) {
        return MedicalStaff.builder().staffId(staffId).fullName(fullName).build();
    }

    @Test
    @DisplayName("Only the departments configured with beds are asked for, and they come back as code and name")
    void listsInpatientDepartments() {
        when(departmentRepository.findByHasBedsTrueAndIsActiveTrueOrderByDepartmentName())
                .thenReturn(List.of(department("DEP_INTERNAL", "INPATIENT", true),
                        department("DEP_SURGERY", "INPATIENT", true)));

        List<InpatientDepartmentResponse> departments = service.listInpatientDepartments();

        assertThat(departments).containsExactly(
                new InpatientDepartmentResponse("DEP_INTERNAL", "Khoa DEP_INTERNAL"),
                new InpatientDepartmentResponse("DEP_SURGERY", "Khoa DEP_SURGERY"));
    }

    @Test
    @DisplayName("No inpatient department gives an empty list")
    void listsNoDepartment() {
        when(departmentRepository.findByHasBedsTrueAndIsActiveTrueOrderByDepartmentName())
                .thenReturn(List.of());

        assertThat(service.listInpatientDepartments()).isEmpty();
    }

    @Test
    @DisplayName("The doctors of an inpatient department come back with their code and name, in the order read")
    void listsDoctorsOfInpatientDepartment() {
        when(departmentRepository.findById("DEP_INTERNAL"))
                .thenReturn(Optional.of(department("DEP_INTERNAL", "INPATIENT", true)));
        when(medicalStaffRepository.findActiveDoctorsOfDepartment("DEP_INTERNAL"))
                .thenReturn(List.of(doctor("NV-26-0005", "BS. Lê Thu Hà"), doctor("NV-26-0007", "BS. Trần Minh")));

        List<DoctorSummary> doctors = service.listDoctorsOfDepartment("DEP_INTERNAL");

        assertThat(doctors).containsExactly(
                new DoctorSummary("NV-26-0005", "BS. Lê Thu Hà"), new DoctorSummary("NV-26-0007", "BS. Trần Minh"));
    }

    @Test
    @DisplayName("A department that does not exist is refused with INP_002 and no doctor is read")
    void unknownDepartment() {
        when(departmentRepository.findById("DEP_NONE")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listDoctorsOfDepartment("DEP_NONE"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_002"));
        verify(medicalStaffRepository, never()).findActiveDoctorsOfDepartment(anyString());
    }

    @Test
    @DisplayName("A department that is not active is refused with INP_002")
    void inactiveDepartment() {
        when(departmentRepository.findById("DEP_OLD"))
                .thenReturn(Optional.of(department("DEP_OLD", "INPATIENT", false)));

        assertThatThrownBy(() -> service.listDoctorsOfDepartment("DEP_OLD"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_002"));
        verify(medicalStaffRepository, never()).findActiveDoctorsOfDepartment(anyString());
    }

    @Test
    @DisplayName("A department that is not an inpatient one is refused with INP_002")
    void outpatientDepartment() {
        when(departmentRepository.findById("DEP_CLINIC"))
                .thenReturn(Optional.of(department("DEP_CLINIC", "OUTPATIENT", true)));

        assertThatThrownBy(() -> service.listDoctorsOfDepartment("DEP_CLINIC"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_002"));
        verify(medicalStaffRepository, never()).findActiveDoctorsOfDepartment(anyString());
    }
}
