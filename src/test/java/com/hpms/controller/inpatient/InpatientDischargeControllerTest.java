package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.inpatient.DischargeRequest;
import com.hpms.dto.response.inpatient.DischargeResponse;
import com.hpms.dto.response.inpatient.DischargeResponse.ReleasedBed;
import com.hpms.enums.BedStatus;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.service.inpatient.InpatientDischargeService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(InpatientDischargeController.class)
class InpatientDischargeControllerTest {

    private static final String URL = "/api/v1/inpatient-records/BA-26-0058/discharge";
    private static final Instant NOW = Instant.parse("2026-12-09T03:20:00Z");
    private static final String CONCLUSION = "Viêm phổi đã đáp ứng kháng sinh, hết sốt 3 ngày.";
    private static final String CONDITION = "Tỉnh táo, SpO2 97% khí trời, ăn uống được.";
    private static final String ADVICE = "Uống đủ kháng sinh 5 ngày, tái khám sau 1 tuần.";
    private static final String BODY = "{\"conclusion\": \"  " + CONCLUSION + "  \", \"dischargeCondition\": \""
            + CONDITION + "\", \"followUpInstructions\": \"" + ADVICE + "\"}";

    private static final DischargeResponse RESULT = new DischargeResponse("BA-26-0058", "DISCHARGED", NOW, NOW, NOW,
            new ReleasedBed("Bed-302A", BedStatus.MAINTENANCE), CONCLUSION, CONDITION, ADVICE);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private InpatientDischargeService dischargeService;

    private static DischargeRequest expected() {
        return new DischargeRequest(CONCLUSION, CONDITION, ADVICE);
    }

    @Test
    @DisplayName("The doctor discharges the patient: 200 with the closed record, texts trimmed, nothing cached")
    void discharges() throws Exception {
        when(dischargeService.discharge(any(), eq("BA-26-0058"), eq(expected()))).thenReturn(Idempotent.fresh(RESULT));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.status").value("DISCHARGED"))
                .andExpect(jsonPath("$.data.releasedBed.bedId").value("Bed-302A"))
                .andExpect(jsonPath("$.data.releasedBed.bedStatus").value("MAINTENANCE"))
                .andExpect(jsonPath("$.data.dischargeCondition").value(CONDITION));
    }

    @Test
    @DisplayName("The same request sent again is 200 with Idempotent-Replayed: true")
    void replay() throws Exception {
        when(dischargeService.discharge(any(), eq("BA-26-0058"), eq(expected()))).thenReturn(Idempotent.replay(RESULT));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    @Test
    @DisplayName("A missing, blank or too short text is a 400 that names the field, and the service is not called")
    void invalidBody() throws Exception {
        String[] bodies = {
                "{}",
                "{\"conclusion\": \"" + CONCLUSION + "\", \"dischargeCondition\": \"" + CONDITION + "\"}",
                "{\"conclusion\": \"" + CONCLUSION + "\", \"dischargeCondition\": \"   \", \"followUpInstructions\": \""
                        + ADVICE + "\"}",
                "{\"conclusion\": \"ngắn\", \"dischargeCondition\": \"" + CONDITION + "\", \"followUpInstructions\": \""
                        + ADVICE + "\"}",
                "{\"conclusion\": \"" + CONCLUSION + "\", \"dischargeCondition\": \"" + CONDITION
                        + "\", \"followUpInstructions\": \"" + "x".repeat(2001) + "\"}"};
        for (String body : bodies) {
            mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body)
                            .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(dischargeService);
    }

    @Test
    @DisplayName("The refusals of the service keep their status and their code")
    void refusalsKeepTheirCode() throws Exception {
        Object[][] cases = {
                {InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND, 404, "INP_006"},
                {InpatientErrorCode.INPATIENT_NOT_UNDER_TREATMENT, 409, "INP_007"},
                {InpatientErrorCode.NOT_ATTENDING_DOCTOR, 403, "INP_008"},
                {InpatientErrorCode.SOURCE_BED_NOT_LINKED, 409, "INP_015"}};
        for (Object[] refusal : cases) {
            doThrow(new AppException((InpatientErrorCode) refusal[0])).when(dischargeService)
                    .discharge(any(), any(), any());

            mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                            .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                    .andExpect(status().is((Integer) refusal[1]))
                    .andExpect(jsonPath("$.errorCode").value(refusal[2]));
        }
    }

    @Test
    @DisplayName("Without a token the answer is 401; nurses and every other role are 403")
    void onlyDoctors() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        for (Role role : new Role[]{Role.NURSE, Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN,
                Role.PATIENT}) {
            mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                            .with(TestTokens.access(role, "DEP_INPATIENT")))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(dischargeService);
    }
}
