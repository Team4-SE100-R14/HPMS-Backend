package com.hpms.controller.account;

import com.hpms.dto.request.account.CreateStaffAccountRequest;
import com.hpms.dto.response.account.StaffAccountCreatedResponse;
import com.hpms.dto.response.account.StaffAccountResponse;
import com.hpms.dto.response.account.TemporaryPasswordResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.account.StaffAccountService;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AdminStaffAccountController.class)
class AdminStaffAccountControllerTest {

    private static final String BASE = "/api/v1/admin/staff-accounts";
    private static final StaffAccountResponse STAFF = new StaffAccountResponse("NV-26-0001", "Trần Thị B",
            LocalDate.of(1985, 3, 2), "FEMALE", "1 Clinic Way", "DOCTOR", "ACTIVE", List.of("DEP_OUTPATIENT"),
            "079xxxxxx123", "090xxxx567", false, 0, true, null, Instant.parse("2026-11-12T03:00:00Z"));
    private static final String CREATE_BODY = "{\"fullName\":\"Trần Thị B\",\"dateOfBirth\":\"1985-03-02\","
            + "\"gender\":\"FEMALE\",\"phoneNumber\":\"0905000567\",\"address\":\"1 Clinic Way\","
            + "\"role\":\"DOCTOR\",\"departmentCodes\":[\"DEP_OUTPATIENT\"]}";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private StaffAccountService staffAccountService;

    // ------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Create should answer 201 with the temporary password and forbid caching")
    void create() throws Exception {
        when(staffAccountService.create(any(CreateStaffAccountRequest.class), eq(TestTokens.USER_ID)))
                .thenReturn(new StaffAccountCreatedResponse(STAFF, "Tmp#Password12345"));

        mockMvc.perform(post(BASE).with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.account.staffId").value("NV-26-0001"))
                .andExpect(jsonPath("$.data.temporaryPassword").value("Tmp#Password12345"));
    }

    @Test
    @DisplayName("Create should reject an administrator role, missing departments and malformed values")
    void createValidation() throws Exception {
        String[] bodies = {
                "{}",
                CREATE_BODY.replace("DOCTOR", "ADMIN"),
                CREATE_BODY.replace("\"departmentCodes\":[\"DEP_OUTPATIENT\"]", "\"departmentCodes\":[]"),
                CREATE_BODY.replace("0905000567", "123"),
                CREATE_BODY.replace("}", ",\"citizenId\":\"123\"}"),
                CREATE_BODY.replace("1985-03-02", "2999-01-01"),
                CREATE_BODY.replace("FEMALE", "ROBOT")
        };
        for (String body : bodies) {
            mockMvc.perform(post(BASE).with(TestTokens.access(Role.ADMIN))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("SYS_002"));
        }
        verifyNoInteractions(staffAccountService);
    }

    // ------------------------------------------------------------------
    // Read
    // ------------------------------------------------------------------

    @Test
    @DisplayName("List should pass the filters and the page to the service and describe the page")
    void list() throws Exception {
        when(staffAccountService.list(any(), any()))
                .thenReturn(new PageImpl<>(List.of(STAFF), PageRequest.of(1, 5), 11));

        mockMvc.perform(get(BASE).with(TestTokens.access(Role.ADMIN))
                        .param("role", "DOCTOR").param("status", "ACTIVE").param("departmentCode", "DEP_OUTPATIENT")
                        .param("q", " tran ").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].staffId").value("NV-26-0001"))
                .andExpect(jsonPath("$.pagination.page").value(1))
                .andExpect(jsonPath("$.pagination.size").value(5))
                .andExpect(jsonPath("$.pagination.totalElements").value(11))
                .andExpect(jsonPath("$.pagination.hasNext").value(true));

        verify(staffAccountService).list(
                new StaffAccountService.Query("DOCTOR", "ACTIVE", "DEP_OUTPATIENT", "tran"), PageRequest.of(1, 5));
    }

    @Test
    @DisplayName("List should refuse unknown filters and page sizes outside the allowed range")
    void listValidation() throws Exception {
        for (String[] param : new String[][] {{"role", "ROBOT"}, {"role", "PATIENT"}, {"status", "FROZEN"},
                {"size", "0"}, {"size", "101"}, {"page", "-1"}}) {
            mockMvc.perform(get(BASE).with(TestTokens.access(Role.ADMIN)).param(param[0], param[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("SYS_006"));
        }
        verifyNoInteractions(staffAccountService);
    }

    @Test
    @DisplayName("Get should return one staff member, and an unknown code should be 404")
    void getOne() throws Exception {
        when(staffAccountService.get("NV-26-0001")).thenReturn(STAFF);
        when(staffAccountService.get("NV-26-9999")).thenThrow(new AppException(AccountErrorCode.STAFF_NOT_FOUND));

        mockMvc.perform(get(BASE + "/NV-26-0001").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.citizenIdMasked").value("079xxxxxx123"));
        mockMvc.perform(get(BASE + "/NV-26-9999").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ACC_001"));
    }

    // ------------------------------------------------------------------
    // Update, lock, reset
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Update should accept a partial body and validate the fields that are present")
    void update() throws Exception {
        when(staffAccountService.update(eq("NV-26-0001"), any(), eq(TestTokens.USER_ID))).thenReturn(STAFF);

        mockMvc.perform(patch(BASE + "/NV-26-0001").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"Trần Thị B\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.staffId").value("NV-26-0001"));
        mockMvc.perform(patch(BASE + "/NV-26-0001").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phoneNumber\":\"123\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Lock and MFA reset should need a reason; unlock should not")
    void lockAndUnlock() throws Exception {
        mockMvc.perform(post(BASE + "/NV-26-0001/lock").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Nghỉ việc\"}"))
                .andExpect(status().isOk());
        verify(staffAccountService).lock("NV-26-0001", "Nghỉ việc", TestTokens.USER_ID);

        mockMvc.perform(post(BASE + "/NV-26-0001/lock").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(BASE + "/NV-26-0001/reset-mfa").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post(BASE + "/NV-26-0001/unlock").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk());
        verify(staffAccountService).unlock("NV-26-0001", TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Reset password should return the temporary password once and forbid caching")
    void resetPassword() throws Exception {
        when(staffAccountService.resetPassword("NV-26-0001", TestTokens.USER_ID))
                .thenReturn(new TemporaryPasswordResponse("NV-26-0001", "Tmp#Password12345"));

        mockMvc.perform(post(BASE + "/NV-26-0001/reset-password").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.temporaryPassword").value("Tmp#Password12345"));
    }

    @Test
    @DisplayName("Resetting the MFA should pass the reason and the administrator to the service")
    void resetMfa() throws Exception {
        mockMvc.perform(post(BASE + "/NV-26-0001/reset-mfa").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Mất điện thoại\"}"))
                .andExpect(status().isOk());

        verify(staffAccountService).resetMfa("NV-26-0001", "Mất điện thoại", TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A refusal from the service should keep its code and status")
    void serviceRefusal() throws Exception {
        org.mockito.Mockito.doThrow(new AppException(AccountErrorCode.SELF_MANAGEMENT_FORBIDDEN))
                .when(staffAccountService).lock(any(), any(), any());

        mockMvc.perform(post(BASE + "/NV-26-0001/lock").with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Tự khoá\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACC_006"));
    }

    // ------------------------------------------------------------------
    // Who may call
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Only administrators may manage staff accounts")
    void onlyAdministrators() throws Exception {
        for (Role role : new Role[] {Role.DOCTOR, Role.NURSE, Role.PARACLINICAL_TECHNICIAN, Role.RECEPTIONIST,
                Role.PATIENT}) {
            mockMvc.perform(get(BASE).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(post(BASE).with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content(CREATE_BODY))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE).with(TestTokens.mfaPending())).andExpect(status().isForbidden());
        verifyNoInteractions(staffAccountService);
    }
}
