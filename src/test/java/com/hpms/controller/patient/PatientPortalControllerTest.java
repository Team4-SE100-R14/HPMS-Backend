package com.hpms.controller.patient;

import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.service.patient.PatientPortalService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(PatientPortalController.class)
class PatientPortalControllerTest {

    private static final String URL = "/api/v1/patient/profile";
    private static final PatientProfileResponse PROFILE = new PatientProfileResponse("BN-26-0001", "HSSK-26-0001",
            "Nguyễn Văn An", LocalDate.of(1985, 8, 15), "MALE", "12 Nguyễn Trãi, Quận 1", "079xxxxxx123",
            "090xxxx567", new PatientProfileResponse.EmergencyContact("Nguyễn Thị Lan (Vợ)", "091xxxx789"),
            "DN4797912345678", LocalDate.of(2026, 11, 12),
            List.of(new PatientProfileResponse.Allergy("Penicillin", "ANAPHYLAXIS", "Sốc phản vệ",
                    LocalDate.of(2024, 3, 2))));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientPortalService portalService;

    @Test
    @DisplayName("A patient reads their profile: 200, masked identifiers, allergies, and nothing cacheable")
    void profile() throws Exception {
        when(portalService.profile(any(), any())).thenReturn(PROFILE);

        mockMvc.perform(get(URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.patientCode").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.healthRecordId").value("HSSK-26-0001"))
                .andExpect(jsonPath("$.data.citizenIdMasked").value("079xxxxxx123"))
                .andExpect(jsonPath("$.data.phoneNumberMasked").value("090xxxx567"))
                .andExpect(jsonPath("$.data.emergencyContact.phoneMasked").value("091xxxx789"))
                .andExpect(jsonPath("$.data.healthInsuranceNumber").value("DN4797912345678"))
                .andExpect(jsonPath("$.data.allergies[0].activeIngredient").value("Penicillin"))
                .andExpect(jsonPath("$.data.allergies[0].manifestation").value("Sốc phản vệ"))
                .andExpect(jsonPath("$.data.citizenId").doesNotExist());

        verify(portalService).profile(TestTokens.USER_ID, null);
    }

    @Test
    @DisplayName("The patient asked for is handed to the service, which refuses anyone but the account's own")
    void askingForAPatient() throws Exception {
        when(portalService.profile(any(), eq("BN-26-0002")))
                .thenThrow(new AppException(PatientErrorCode.HEALTH_RECORD_ACCESS_FORBIDDEN));

        mockMvc.perform(get(URL).param("patientId", "BN-26-0002").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_013"))
                .andExpect(jsonPath("$.message")
                        .value("Bạn không có quyền xem hồ sơ sức khỏe ngoài tài khoản đã đăng ký."));
    }

    @Test
    @DisplayName("An account that belongs to no patient is 404 with PAT_014")
    void accountNotLinked() throws Exception {
        when(portalService.profile(any(), any()))
                .thenThrow(new AppException(PatientErrorCode.PATIENT_ACCOUNT_NOT_LINKED));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_014"));
    }

    @Test
    @DisplayName("Only a patient may use the portal: staff and admins get 403 and the service is not reached")
    void onlyPatients() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(portalService);
    }

    @Test
    @DisplayName("Without a token the portal is 401")
    void needsAToken() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(portalService);
    }
}
