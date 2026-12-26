package com.hpms.controller.department;

import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.department.AdminBedResponse;
import com.hpms.dto.response.department.BulkBedImportResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.DepartmentErrorCode;
import com.hpms.service.department.AdminBedService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AdminBedController.class)
class AdminBedControllerTest {

    private static final String BASE = "/api/v1/admin/beds";
    private static final Instant NOW = Instant.parse("2026-12-23T04:00:00Z");
    private static final AdminBedResponse BED = new AdminBedResponse(
            "Bed-401A", "401", "DEP_CARDIO", "Khoa Tim mạch", "AVAILABLE", NOW, NOW);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AdminBedService adminBedService;

    @Test
    @DisplayName("Admin can add a bed to a bed-enabled department and receive 201")
    void createBed() throws Exception {
        when(adminBedService.createBed(any(CreateBedRequest.class), eq(TestTokens.USER_ID)))
                .thenReturn(BED);

        mockMvc.perform(post(BASE).with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bedId\":\"Bed-401A\",\"roomNumber\":\"401\",\"departmentCode\":\"DEP_CARDIO\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.bedId").value("Bed-401A"))
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_CARDIO"));
    }

    @Test
    @DisplayName("Adding a bed to a department with hasBeds=false returns 422 DEP_007")
    void createBedDisallowedDepartment() throws Exception {
        when(adminBedService.createBed(any(CreateBedRequest.class), eq(TestTokens.USER_ID)))
                .thenThrow(new AppException(DepartmentErrorCode.BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS));

        mockMvc.perform(post(BASE).with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bedId\":\"Bed-LAB1\",\"roomNumber\":\"L01\",\"departmentCode\":\"DEP_LABORATORY\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DEP_007"));
    }

    @Test
    @DisplayName("Admin can list beds filtered by departmentCode")
    void listBeds() throws Exception {
        when(adminBedService.listBeds("DEP_CARDIO")).thenReturn(List.of(BED));

        mockMvc.perform(get(BASE).with(TestTokens.access(Role.ADMIN))
                        .param("departmentCode", "DEP_CARDIO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].bedId").value("Bed-401A"));
    }

    @Test
    @DisplayName("Non-admin roles are forbidden from /api/v1/admin/beds")
    void nonAdminForbidden() throws Exception {
        mockMvc.perform(get(BASE).with(TestTokens.access(Role.NURSE)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminBedService);
    }

    @Test
    @DisplayName("Admin can download XLSX bed import template")
    void downloadTemplate() throws Exception {
        when(adminBedService.generateImportTemplate()).thenReturn(new byte[]{1, 2, 3});

        mockMvc.perform(get(BASE + "/import-template").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"mau-nhap-giuong-benh.xlsx\""));
    }

    @Test
    @DisplayName("Admin can bulk import beds from Excel file")
    void importBeds() throws Exception {
        BulkBedImportResponse summary = new BulkBedImportResponse(
                "DEP_CARDIO", "Khoa Tim mạch", 1, 1, 0, List.of(BED), List.of());
        when(adminBedService.importBeds(eq("DEP_CARDIO"), any(), eq(TestTokens.USER_ID)))
                .thenReturn(summary);

        MockMultipartFile file = new MockMultipartFile(
                "file", "beds.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                new byte[]{1, 2, 3});

        mockMvc.perform(multipart(BASE + "/import")
                        .file(file)
                        .param("departmentCode", "DEP_CARDIO")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdCount").value(1))
                .andExpect(jsonPath("$.data.failedCount").value(0));
    }
}
