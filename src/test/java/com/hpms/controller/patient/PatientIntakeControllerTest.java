package com.hpms.controller.patient;

import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.request.patient.SearchPatientRequest;
import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.dto.response.patient.PatientRegisteredResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.service.patient.PatientRegistrationService;
import com.hpms.service.patient.PatientSearchService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(PatientIntakeController.class)
class PatientIntakeControllerTest {

    private static final PatientSummaryResponse SUMMARY = new PatientSummaryResponse("BN-26-0001", "HSSK-26-0001",
            "Nguyễn Văn A", LocalDate.of(1990, 5, 17), "MALE", "079xxxxxx123", "090xxxx567",
            LocalDate.of(2026, 11, 12));
    private static final PatientDetailResponse DETAIL = new PatientDetailResponse("BN-26-0001", "HSSK-26-0001",
            "Nguyễn Văn A", false, LocalDate.of(1990, 5, 17), "MALE", "079xxxxxx123", "090xxxx567", "Lê Thị B",
            "091xxxx999", LocalDate.of(2026, 11, 12));
    private static final String REGISTRATION = "{\"fullName\":\"Nguyễn Văn A\",\"dateOfBirth\":\"1990-05-17\","
            + "\"gender\":\"MALE\",\"phoneNumber\":\"0905000567\",\"emergencyContactName\":\"Lê Thị B\","
            + "\"emergencyContactPhone\":\"0915000999\"}";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientSearchService searchService;
    @MockitoBean private PatientRegistrationService registrationService;

    // ------------------------------------------------------------------
    // Search
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Search should pass the criteria and the caller to the service and answer without caching")
    void search() throws Exception {
        when(searchService.search(any(SearchPatientRequest.class), eq(TestTokens.USER_ID))).thenReturn(List.of(SUMMARY));

        mockMvc.perform(post("/api/v1/patients/search").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"citizenId\":\"079090000123\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].patientId").value("BN-26-0001"))
                .andExpect(jsonPath("$.data[0].healthRecordId").value("HSSK-26-0001"))
                .andExpect(jsonPath("$.data[0].citizenIdMasked").value("079xxxxxx123"));

        verify(searchService).search(
                new SearchPatientRequest("079090000123", null, null, null), TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Search with no match should say so in the message and still be 200")
    void searchWithoutMatch() throws Exception {
        when(searchService.search(any(), any())).thenReturn(List.of());

        mockMvc.perform(post("/api/v1/patients/search").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phoneNumber\":\"0905000567\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0))
                .andExpect(jsonPath("$.message").value("Không tìm thấy bệnh nhân trùng khớp"));
    }

    @Test
    @DisplayName("Search with malformed values should be a validation error and never reach the service")
    void searchValidation() throws Exception {
        for (String body : new String[] {"{\"citizenId\":\"123\"}", "{\"phoneNumber\":\"12345\"}",
                "{\"dateOfBirth\":\"2999-01-01\",\"fullName\":\"A\"}", "not json"}) {
            mockMvc.perform(post("/api/v1/patients/search").with(TestTokens.access(Role.RECEPTIONIST))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(searchService);
    }

    @Test
    @DisplayName("A refusal from the service should keep its code and status")
    void searchCriteriaRefused() throws Exception {
        when(searchService.search(any(), any())).thenThrow(new AppException(PatientErrorCode.SEARCH_CRITERIA_INVALID));

        mockMvc.perform(post("/api/v1/patients/search").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("PAT_010"));
    }

    // ------------------------------------------------------------------
    // Detail
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Detail should return the masked patient without client caching")
    void detail() throws Exception {
        when(searchService.getDetail("BN-26-0001", TestTokens.USER_ID)).thenReturn(DETAIL);

        mockMvc.perform(get("/api/v1/patients/BN-26-0001").with(TestTokens.access(Role.RECEPTIONIST)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.patientId").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.emergencyContactPhoneMasked").value("091xxxx999"))
                .andExpect(jsonPath("$.data.address").doesNotExist())
                .andExpect(jsonPath("$.data.temporary").value(false));
    }

    @Test
    @DisplayName("Detail of a temporary patient should show the flag and no invented date of birth, gender or phone number")
    void detailOfATemporaryPatient() throws Exception {
        PatientDetailResponse temporary = new PatientDetailResponse("BN-26-0450", "HSSK-26-0450", "CODE RED - 26-0450",
                true, null, null, null, null, null, null, LocalDate.of(2026, 11, 12));
        when(searchService.getDetail("BN-26-0450", TestTokens.USER_ID)).thenReturn(temporary);

        mockMvc.perform(get("/api/v1/patients/BN-26-0450").with(TestTokens.access(Role.RECEPTIONIST)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.temporary").value(true))
                .andExpect(jsonPath("$.data.fullName").value("CODE RED - 26-0450"))
                .andExpect(jsonPath("$.data.dateOfBirth").doesNotExist())
                .andExpect(jsonPath("$.data.gender").doesNotExist())
                .andExpect(jsonPath("$.data.phoneNumberMasked").doesNotExist())
                .andExpect(jsonPath("$.data.emergencyContactName").doesNotExist());
    }

    @Test
    @DisplayName("Detail of an unknown patient should be 404 with the patient error code")
    void detailNotFound() throws Exception {
        when(searchService.getDetail(any(), any())).thenThrow(new AppException(PatientErrorCode.PATIENT_NOT_FOUND));

        mockMvc.perform(get("/api/v1/patients/BN-26-9999").with(TestTokens.access(Role.RECEPTIONIST)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_001"));
    }

    // ------------------------------------------------------------------
    // Register
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Register should answer 201 with the new codes and the shared-phone flag")
    void register() throws Exception {
        when(registrationService.register(any(RegisterPatientRequest.class), eq(TestTokens.USER_ID)))
                .thenReturn(new PatientRegisteredResponse(SUMMARY, true));

        mockMvc.perform(post("/api/v1/patients").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTRATION))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.patient.patientId").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.patient.healthRecordId").value("HSSK-26-0001"))
                .andExpect(jsonPath("$.data.phoneSharedWithOtherPatient").value(true));
    }

    @Test
    @DisplayName("Register should reject missing or malformed details before calling the service")
    void registerValidation() throws Exception {
        String[] bodies = {
                "{}",
                REGISTRATION.replace("\"emergencyContactName\":\"Lê Thị B\",", ""),
                REGISTRATION.replace("MALE", "ROBOT"),
                REGISTRATION.replace("0905000567", "12345"),
                REGISTRATION.replace("1990-05-17", "2999-01-01"),
                REGISTRATION.replace("}", ",\"citizenId\":\"123\"}"),
                REGISTRATION.replace("}", ",\"healthInsuranceNumber\":\"x\"}")
        };
        for (String body : bodies) {
            mockMvc.perform(post("/api/v1/patients").with(TestTokens.access(Role.RECEPTIONIST))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("SYS_002"));
        }
        verify(registrationService, never()).register(any(), any());
    }

    @Test
    @DisplayName("A duplicate citizen ID from the service should be a 409")
    void registerDuplicate() throws Exception {
        when(registrationService.register(any(), any()))
                .thenThrow(new AppException(PatientErrorCode.CITIZEN_ID_ALREADY_EXISTS));

        mockMvc.perform(post("/api/v1/patients").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTRATION))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("PAT_002"));
    }

    // ------------------------------------------------------------------
    // Who may call
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Every role except receptionist should get 403 on all three routes")
    void otherRolesAreForbidden() throws Exception {
        for (Role role : new Role[] {Role.ADMIN, Role.DOCTOR, Role.NURSE, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT}) {
            mockMvc.perform(post("/api/v1/patients/search").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"citizenId\":\"079090000123\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/patients/BN-26-0001").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/patients").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content(REGISTRATION))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(searchService, registrationService);
    }

    @Test
    @DisplayName("Without a token, or with a half-finished login, nothing is allowed")
    void unauthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/patients/BN-26-0001")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/patients").contentType(MediaType.APPLICATION_JSON).content(REGISTRATION))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/patients/BN-26-0001").with(TestTokens.mfaPending()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/patients/BN-26-0001").with(TestTokens.passwordChangeOnly(Role.RECEPTIONIST)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(searchService, registrationService);
    }
}
