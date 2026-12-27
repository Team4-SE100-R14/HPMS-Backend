package com.hpms.controller.account;

import com.hpms.dto.request.account.RegisterPatientAccountRequest;
import com.hpms.dto.response.account.PatientAccountResponse;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.account.PatientAccountService;
import com.hpms.support.ControllerSliceTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(PublicPatientAccountController.class)
class PublicPatientAccountControllerTest {

    private static final String URL = "/api/v1/public/patient-accounts";
    private static final String BODY = "{\"patientCode\":\"BN-26-0001\",\"citizenId\":\"079090000123\","
            + "\"dateOfBirth\":\"1990-05-17\",\"password\":\"Patient#Pass123\",\"healthDataConsent\":true}";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientAccountService patientAccountService;

    private ResultActions register(String body) throws Exception {
        return mockMvc.perform(post(URL).with(request -> {
            request.setRemoteAddr("203.0.113.9");
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("A patient with no token should get 201 and the service should see the client address")
    void register() throws Exception {
        when(patientAccountService.register(any(), anyString()))
                .thenReturn(new PatientAccountResponse("BN-26-0001", "BN-26-0001"));

        register(BODY)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.patientCode").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.username").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.password").doesNotExist());

        verify(patientAccountService).register(
                new RegisterPatientAccountRequest("BN-26-0001", "079090000123", LocalDate.of(1990, 5, 17),
                        "Patient#Pass123", true), "203.0.113.9");
    }

    @Test
    @DisplayName("Malformed input should be a 400 and never reach the service")
    void validation() throws Exception {
        String[] bodies = {
                "{}",
                BODY.replace("Patient#Pass123", "weak"),
                BODY.replace("079090000123", "123"),
                BODY.replace("1990-05-17", "2999-01-01"),
                BODY.replace("BN-26-0001", ""),
                BODY.replace("\"healthDataConsent\":true", "\"healthDataConsent\":false"),
                BODY.replace(",\"healthDataConsent\":true", "")
        };
        for (String body : bodies) {
            register(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_002"));
        }
        verifyNoInteractions(patientAccountService);
    }

    @Test
    @DisplayName("A rejected registration and a rate limit should keep their codes and statuses")
    void refusals() throws Exception {
        when(patientAccountService.register(any(), anyString()))
                .thenThrow(new AppException(AccountErrorCode.REGISTRATION_REJECTED))
                .thenThrow(new AppException(AccountErrorCode.TOO_MANY_ATTEMPTS))
                .thenThrow(new AppException(AccountErrorCode.RATE_LIMITER_UNAVAILABLE));

        register(BODY).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("ACC_012"));
        register(BODY).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.errorCode").value("ACC_013"));
        register(BODY).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.errorCode").value("ACC_014"));
    }
}
