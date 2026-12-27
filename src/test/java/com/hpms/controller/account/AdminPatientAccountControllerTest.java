package com.hpms.controller.account;

import com.hpms.dto.response.account.PatientAccountAdminResponse;
import com.hpms.dto.response.account.PatientTemporaryPasswordResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.account.PatientAccountAdminService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AdminPatientAccountController.class)
class AdminPatientAccountControllerTest {

    private static final String BASE = "/api/v1/admin/patient-accounts/BN-26-0001";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientAccountAdminService service;

    @Test
    @DisplayName("List should return paginated patient accounts and reject invalid status filter")
    void listPatients() throws Exception {
        PatientAccountAdminResponse row = new PatientAccountAdminResponse("BN-26-0001", "Nguyễn Văn A",
                "ACTIVE", true, 8, false, null, null, "090xxxx567", "079xxxxxx123");
        when(service.list(new PatientAccountAdminService.Query("ACTIVE", "BN-26"), PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/admin/patient-accounts")
                        .param("status", "ACTIVE")
                        .param("q", "BN-26")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].patientCode").value("BN-26-0001"))
                .andExpect(jsonPath("$.data[0].phoneNumberMasked").value("090xxxx567"))
                .andExpect(jsonPath("$.pagination.totalElements").value(1));

        mockMvc.perform(get("/api/v1/admin/patient-accounts")
                        .param("status", "INVALID")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Get should return the login state of a patient, and a patient without a login should be a 409")
    void getOne() throws Exception {
        when(service.get("BN-26-0001")).thenReturn(new PatientAccountAdminResponse("BN-26-0001", "Nguyễn Văn A",
                "ACTIVE", true, 8, false, null, null));
        when(service.get("BN-26-0002")).thenThrow(new AppException(AccountErrorCode.PATIENT_HAS_NO_ACCOUNT));

        mockMvc.perform(get(BASE).with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.recoveryCodesRemaining").value(8));
        mockMvc.perform(get("/api/v1/admin/patient-accounts/BN-26-0002").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ACC_015"));
    }

    @Test
    @DisplayName("Lock and MFA reset should need a reason and pass it with the administrator to the service")
    void lockAndResetMfa() throws Exception {
        mockMvc.perform(post(BASE + "/lock").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Nghi ngờ bị lộ\"}"))
                .andExpect(status().isOk());
        verify(service).lock("BN-26-0001", "Nghi ngờ bị lộ", TestTokens.USER_ID);

        mockMvc.perform(post(BASE + "/reset-mfa").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Mất điện thoại\"}"))
                .andExpect(status().isOk());
        verify(service).resetMfa("BN-26-0001", "Mất điện thoại", TestTokens.USER_ID);

        for (String action : new String[] {"/lock", "/reset-mfa", "/health-record/lock"}) {
            mockMvc.perform(post(BASE + action).with(TestTokens.access(Role.ADMIN))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("Locking a health record returns updated patient state and enforces ADMIN-only access")
    void lockHealthRecord() throws Exception {
        PatientAccountAdminResponse locked = new PatientAccountAdminResponse("BN-26-0001", "Nguyễn Văn A",
                "ACTIVE", true, 8, false, null, null, "090xxxx567", "079xxxxxx123",
                "HSSK-26-0001", "LOCKED", "Đóng hồ sơ lưu trữ", null);
        when(service.lockHealthRecord("BN-26-0001", "Đóng hồ sơ lưu trữ", TestTokens.USER_ID)).thenReturn(locked);

        mockMvc.perform(post(BASE + "/health-record/lock").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Đóng hồ sơ lưu trữ\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.healthRecordId").value("HSSK-26-0001"))
                .andExpect(jsonPath("$.data.healthRecordStatus").value("LOCKED"))
                .andExpect(jsonPath("$.data.healthRecordLockReason").value("Đóng hồ sơ lưu trữ"));
        verify(service).lockHealthRecord("BN-26-0001", "Đóng hồ sơ lưu trữ", TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Unlock should need no body")
    void unlock() throws Exception {
        mockMvc.perform(post(BASE + "/unlock").with(TestTokens.access(Role.ADMIN))).andExpect(status().isOk());

        verify(service).unlock("BN-26-0001", TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Reset password should return the temporary password once and forbid caching")
    void resetPassword() throws Exception {
        when(service.resetPassword("BN-26-0001", TestTokens.USER_ID))
                .thenReturn(new PatientTemporaryPasswordResponse("BN-26-0001", "Tmp#Password12345"));

        mockMvc.perform(post(BASE + "/reset-password").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.temporaryPassword").value("Tmp#Password12345"));
    }

    @Test
    @DisplayName("Only administrators may manage patient logins")
    void onlyAdministrators() throws Exception {
        for (Role role : new Role[] {Role.DOCTOR, Role.NURSE, Role.PARACLINICAL_TECHNICIAN, Role.RECEPTIONIST,
                Role.PATIENT}) {
            mockMvc.perform(get(BASE).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(post(BASE + "/reset-password").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
}
