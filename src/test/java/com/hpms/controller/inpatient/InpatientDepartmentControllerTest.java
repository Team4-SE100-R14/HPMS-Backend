package com.hpms.controller.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.InpatientDepartmentResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.service.inpatient.InpatientDepartmentService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(InpatientDepartmentController.class)
class InpatientDepartmentControllerTest {

    private static final String DEPARTMENTS_URL = "/api/v1/inpatient-departments";
    private static final String DOCTORS_URL = DEPARTMENTS_URL + "/DEP_INTERNAL/doctors";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private InpatientDepartmentService departmentService;

    @Test
    @DisplayName("A doctor reads the inpatient departments to choose from")
    void doctorListsDepartments() throws Exception {
        when(departmentService.listInpatientDepartments())
                .thenReturn(List.of(new InpatientDepartmentResponse("DEP_INTERNAL", "Khoa Nội tổng hợp")));

        mockMvc.perform(get(DEPARTMENTS_URL).with(TestTokens.access(Role.DOCTOR, "DEP_CLINIC")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].departmentCode").value("DEP_INTERNAL"))
                .andExpect(jsonPath("$.data[0].departmentName").value("Khoa Nội tổng hợp"));
    }

    @Test
    @DisplayName("A nurse reads the doctors of a department by its code in the URL")
    void nurseListsDoctors() throws Exception {
        when(departmentService.listDoctorsOfDepartment("DEP_INTERNAL"))
                .thenReturn(List.of(new DoctorSummary("NV-26-0005", "BS. Lê Thu Hà")));

        mockMvc.perform(get(DOCTORS_URL).with(TestTokens.access(Role.NURSE, "DEP_INTERNAL")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].staffId").value("NV-26-0005"))
                .andExpect(jsonPath("$.data[0].fullName").value("BS. Lê Thu Hà"));
    }

    @Test
    @DisplayName("A department that does not take inpatients is answered 422 with INP_002")
    void departmentRefused() throws Exception {
        when(departmentService.listDoctorsOfDepartment("DEP_INTERNAL"))
                .thenThrow(new AppException(InpatientErrorCode.TREATMENT_DEPARTMENT_INVALID));

        mockMvc.perform(get(DOCTORS_URL).with(TestTokens.access(Role.DOCTOR, "DEP_INTERNAL")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INP_002"));
    }

    @Test
    @DisplayName("Without a token the answer is 401 on both endpoints")
    void noToken() throws Exception {
        mockMvc.perform(get(DEPARTMENTS_URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(DOCTORS_URL)).andExpect(status().isUnauthorized());

        verifyNoInteractions(departmentService);
    }

    @Test
    @DisplayName("Only nurses and doctors may read the choices: every other role is refused with 403")
    void onlyNursesAndDoctors() throws Exception {
        for (Role role : new Role[]{Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            mockMvc.perform(get(DEPARTMENTS_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(get(DOCTORS_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }

        verifyNoInteractions(departmentService);
    }
}
