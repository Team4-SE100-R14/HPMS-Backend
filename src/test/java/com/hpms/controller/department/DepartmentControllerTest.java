package com.hpms.controller.department;

import com.hpms.dto.response.department.DepartmentResponse;
import com.hpms.enums.Role;
import com.hpms.service.department.DepartmentService;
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

@ControllerSliceTest(DepartmentController.class)
class DepartmentControllerTest {

    private static final String BASE = "/api/v1/departments";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private DepartmentService departmentService;

    @Test
    @DisplayName("Authenticated staff can read active departments from /api/v1/departments")
    void staffCanListActiveDepartments() throws Exception {
        when(departmentService.listDepartments(new DepartmentService.Filter(true, null, null, null)))
                .thenReturn(List.of(new DepartmentResponse("DEP_CARDIO", "Khoa Tim mạch", "INPATIENT", true, true, 2, 5)));

        mockMvc.perform(get(BASE).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].departmentCode").value("DEP_CARDIO"))
                .andExpect(jsonPath("$.data[0].hasBeds").value(true));
    }

    @Test
    @DisplayName("Patients cannot access staff department catalog")
    void patientForbidden() throws Exception {
        mockMvc.perform(get(BASE).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(departmentService);
    }
}
