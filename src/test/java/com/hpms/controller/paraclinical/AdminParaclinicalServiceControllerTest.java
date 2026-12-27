package com.hpms.controller.paraclinical;

import com.hpms.dto.response.paraclinical.AdminParaclinicalServiceResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.service.paraclinical.ParaclinicalServiceAdminService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AdminParaclinicalServiceController.class)
class AdminParaclinicalServiceControllerTest {

    private static final String URL = "/api/v1/admin/paraclinical-services";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ParaclinicalServiceAdminService adminService;

    private static AdminParaclinicalServiceResponse sampleService(boolean active) {
        return new AdminParaclinicalServiceResponse(
                "XN-CRP",
                "Định lượng CRP",
                "LABORATORY",
                "Đánh giá đáp ứng viêm",
                false,
                active);
    }

    @Test
    @DisplayName("ADMIN can list, create, and update paraclinical services")
    void adminCrudFlows() throws Exception {
        when(adminService.listServices(any())).thenReturn(List.of(sampleService(true)));
        when(adminService.createService(any(), eq(TestTokens.USER_ID))).thenReturn(sampleService(true));
        when(adminService.updateService(eq("XN-CRP"), any(), eq(TestTokens.USER_ID))).thenReturn(sampleService(false));

        mockMvc.perform(get(URL).param("type", "LABORATORY").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].serviceCode").value("XN-CRP"))
                .andExpect(jsonPath("$.data[0].isActive").value(true));

        mockMvc.perform(post(URL)
                        .with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceCode": "XN-CRP",
                                  "serviceName": "Định lượng CRP",
                                  "serviceType": "LABORATORY",
                                  "description": "Đánh giá đáp ứng viêm",
                                  "requiresMediaAttachment": false
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.serviceCode").value("XN-CRP"));

        mockMvc.perform(patch(URL + "/XN-CRP")
                        .with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isActive\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isActive").value(false));

        verify(adminService).createService(any(), eq(TestTokens.USER_ID));
        verify(adminService).updateService(eq("XN-CRP"), any(), eq(TestTokens.USER_ID));
    }

    @Test
    @DisplayName("Invalid payloads return 400 SYS_002 and duplicate codes return 409 CLS_024")
    void validationAndDuplicateErrors() throws Exception {
        mockMvc.perform(post(URL)
                        .with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceCode": "invalid code!",
                                  "serviceName": "",
                                  "serviceType": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));

        verifyNoInteractions(adminService);

        when(adminService.createService(any(), eq(TestTokens.USER_ID)))
                .thenThrow(new AppException(ParaclinicalErrorCode.SERVICE_CODE_ALREADY_EXISTS));

        mockMvc.perform(post(URL)
                        .with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceCode": "XN-CBC",
                                  "serviceName": "Công thức máu",
                                  "serviceType": "LABORATORY"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_024"));
    }

    @Test
    @DisplayName("Non-ADMIN roles are forbidden and unauthenticated requests get 401")
    void restrictsAccessToAdmin() throws Exception {
        for (Role role : new Role[] {Role.PARACLINICAL_TECHNICIAN, Role.DOCTOR, Role.NURSE,
                Role.RECEPTIONIST, Role.PATIENT}) {
            mockMvc.perform(get(URL).with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }

        mockMvc.perform(get(URL))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(adminService);
    }
}
