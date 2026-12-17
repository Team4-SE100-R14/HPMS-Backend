package com.hpms.controller.analytics;

import com.hpms.dto.response.analytics.AiReportCallbackResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.analytics.AiReportService;
import com.hpms.support.ControllerSliceTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AiReportCallbackController.class)
@TestPropertySource(properties = "hpms.analytics.callback.token=test-secret")
class AiReportCallbackControllerTest {

    private static final String URL = "/api/v1/analytics/ai-report/air_1/callback";
    private static final String BODY = """
            {"reportId":"air_1","reportMonth":"2026-11","status":"VERIFIED","attempts":1,
             "mismatchCount":0,"aiInsightSummary":"summary","aiInsightFull":"full",
             "reportS3Key":"reports/year=2026/month=11/hpms_executive_report.json",
             "executionArn":"arn:aws:states:ap-southeast-2:1:execution:hpms/1"}
            """;

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AiReportService aiReportService;

    @Test
    @DisplayName("The pipeline applies a verified result with the shared secret and no user JWT")
    void appliesResult() throws Exception {
        when(aiReportService.applyResult(eq("air_1"), any()))
                .thenReturn(new AiReportCallbackResponse(true, "air_1", "VERIFIED"));

        mockMvc.perform(post(URL)
                        .header(AiReportCallbackController.TOKEN_HEADER, "test-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(true))
                .andExpect(jsonPath("$.status").value("VERIFIED"));
    }

    @Test
    @DisplayName("A missing or wrong callback token is a 401 and the service is never called")
    void rejectsWrongToken() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(URL)
                        .header(AiReportCallbackController.TOKEN_HEADER, "wrong")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(aiReportService);
    }

    @Test
    @DisplayName("An invalid payload is a 400 from the service")
    void rejectsInvalidPayload() throws Exception {
        when(aiReportService.applyResult(eq("air_1"), any()))
                .thenThrow(new AppException(ReportErrorCode.AI_REPORT_CALLBACK_INVALID));

        mockMvc.perform(post(URL)
                        .header(AiReportCallbackController.TOKEN_HEADER, "test-secret")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("RPT_022"));
    }
}
