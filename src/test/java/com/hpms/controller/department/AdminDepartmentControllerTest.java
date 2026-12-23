package com.hpms.controller.department;

import com.hpms.dto.request.department.CreateDepartmentRequest;
import com.hpms.dto.request.department.UpdateDepartmentRequest;
import com.hpms.dto.response.department.DepartmentResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.DepartmentErrorCode;
import com.hpms.service.department.DepartmentService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AdminDepartmentController.class)
class AdminDepartmentControllerTest {

    private static final String BASE = "/api/v1/admin/departments";
    private static final DepartmentResponse CARDIO = new DepartmentResponse(
            "DEP_CARDIO", "Khoa Tim mạch", "INPATIENT", true, true, 4, 10);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private DepartmentService departmentService;

    @Test
    @DisplayName("Admin can create a new department and receive 201")
    void create() throws Exception {
        when(departmentService.createDepartment(any(CreateDepartmentRequest.class), eq(TestTokens.USER_ID)))
                .thenReturn(CARDIO);

        mockMvc.perform(post(BASE).with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentCode\":\"DEP_CARDIO\",\"departmentName\":\"Khoa Tim mạch\","
                                + "\"departmentType\":\"INPATIENT\",\"hasBeds\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_CARDIO"))
                .andExpect(jsonPath("$.data.hasBeds").value(true));
    }

    @Test
    @DisplayName("Non-admin roles are forbidden from /api/v1/admin/departments")
    void nonAdminForbidden() throws Exception {
        mockMvc.perform(get(BASE).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(departmentService);
    }

    @Test
    @DisplayName("Admin can list departments with filters")
    void list() throws Exception {
        when(departmentService.listDepartments(new DepartmentService.Filter(false, true, "INPATIENT", "tim")))
                .thenReturn(List.of(CARDIO));

        mockMvc.perform(get(BASE).with(TestTokens.access(Role.ADMIN))
                        .param("hasBeds", "true")
                        .param("type", "INPATIENT")
                        .param("q", "tim"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].departmentCode").value("DEP_CARDIO"))
                .andExpect(jsonPath("$.data[0].bedCount").value(10));
    }

    @Test
    @DisplayName("Admin can toggle hasBeds via PATCH")
    void patchDepartment() throws Exception {
        when(departmentService.updateDepartment(eq("DEP_CARDIO"), any(UpdateDepartmentRequest.class), eq(TestTokens.USER_ID)))
                .thenReturn(CARDIO);

        mockMvc.perform(patch(BASE + "/DEP_CARDIO").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hasBeds\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasBeds").value(true));
    }

    @Test
    @DisplayName("Deleting a department with dependencies returns 409 DEP_004")
    void deleteWithDependenciesConflict() throws Exception {
        doThrow(new AppException(DepartmentErrorCode.DEPARTMENT_DELETE_HAS_DEPENDENCIES))
                .when(departmentService).deleteDepartment("DEP_CARDIO", TestTokens.USER_ID);

        mockMvc.perform(delete(BASE + "/DEP_CARDIO").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DEP_004"));
        verify(departmentService).deleteDepartment("DEP_CARDIO", TestTokens.USER_ID);
    }
}
