package com.hpms.controller.encounter;

import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.response.encounter.AddendumResponse;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.service.encounter.AddendumOutcome;
import com.hpms.service.encounter.EncounterAddendumService;
import com.hpms.service.encounter.EncounterSignOffService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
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

@ControllerSliceTest(EncounterController.class)
class EncounterControllerTest {

    private static final String ENCOUNTER = "PK-26-0001";
    private static final String KEY = "4f0c9a52-8d1e-4b0a-9a57-1c2d3e4f5a6b";
    private static final SignedEncounterResponse SIGNED = new SignedEncounterResponse(ENCOUNTER, "COMPLETED", true,
            "Uống thuốc đủ liều", Instant.parse("2026-11-14T03:00:00Z"), "NV-26-0001");
    private static final AddendumResponse ADDENDUM = new AddendumResponse("ADD-26-0001", ENCOUNTER,
            "Bổ sung kết quả đo huyết áp", "Ghi nhầm chỉ số", Instant.parse("2026-11-14T04:00:00Z"),
            "NV-26-0001", "BS. Nguyễn", true);
    private static final String SIGN_OFF_BODY = "{\"treatmentConclusion\":\"Uống thuốc đủ liều\"}";
    private static final String ADDENDUM_BODY =
            "{\"content\":\"Bổ sung kết quả đo huyết áp\",\"reason\":\"Ghi nhầm chỉ số\"}";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private EncounterSignOffService signOffService;
    @MockitoBean private EncounterAddendumService addendumService;

    @Test
    @DisplayName("Sign-off should pass the conclusion and the caller to the service and answer without caching")
    void signOff() throws Exception {
        when(signOffService.signOff(any(), any(), any())).thenReturn(SIGNED);

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/sign-off").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(SIGN_OFF_BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.locked").value(true));

        verify(signOffService).signOff(ENCOUNTER, new SignOffRequest("Uống thuốc đủ liều"), TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A refused sign-off should come back with the error code and its HTTP status")
    void signOffRefused() throws Exception {
        when(signOffService.signOff(any(), any(), any()))
                .thenThrow(new AppException(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS));

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/sign-off").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(SIGN_OFF_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("CLI_006"));
    }

    @Test
    @DisplayName("Adding an addendum should answer 201 with the new addendum")
    void addAddendum() throws Exception {
        when(addendumService.add(any(), any(), any(), any())).thenReturn(new AddendumOutcome(ADDENDUM, false));

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/addenda").with(TestTokens.access(Role.DOCTOR))
                        .header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(ADDENDUM_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.addendumId").value("ADD-26-0001"))
                .andExpect(jsonPath("$.data.locked").value(true));

        verify(addendumService).add(ENCOUNTER,
                new AddendumRequest("Bổ sung kết quả đo huyết áp", "Ghi nhầm chỉ số"), KEY, TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A retried addendum should answer 200 with the first one and the replay header")
    void replayedAddendum() throws Exception {
        when(addendumService.add(any(), any(), any(), any())).thenReturn(new AddendumOutcome(ADDENDUM, true));

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/addenda").with(TestTokens.access(Role.DOCTOR))
                        .header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(ADDENDUM_BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.data.addendumId").value("ADD-26-0001"));
    }

    @Test
    @DisplayName("A missing key should reach the service as null, which answers CLI_011")
    void missingKeyIsAnsweredByTheService() throws Exception {
        when(addendumService.add(any(), any(), any(), any()))
                .thenThrow(new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID));

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/addenda").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(ADDENDUM_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("CLI_011"));
    }

    @Test
    @DisplayName("An invalid addendum should be a validation error and never reach the service")
    void addendumValidation() throws Exception {
        String[] bodies = {
                "{\"content\":\"quá ngắn\",\"reason\":\"Ghi nhầm chỉ số\"}",
                "{\"content\":\"Bổ sung kết quả đo huyết áp\",\"reason\":\"ngắn\"}",
                "{\"content\":\"Bổ sung kết quả đo huyết áp\"}",
                "{\"content\":\"" + "x".repeat(2001) + "\",\"reason\":\"Ghi nhầm chỉ số\"}",
                "{\"content\":\"Bổ sung kết quả đo huyết áp\",\"reason\":\"" + "y".repeat(256) + "\"}"
        };
        for (String body : bodies) {
            mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/addenda").with(TestTokens.access(Role.DOCTOR))
                            .header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false));
        }
        verifyNoInteractions(addendumService);
    }

    @Test
    @DisplayName("Listing the addenda should return them in the order the service gives")
    void listAddenda() throws Exception {
        when(addendumService.list(any(), any())).thenReturn(List.of(ADDENDUM));

        mockMvc.perform(get("/api/v1/encounters/" + ENCOUNTER + "/addenda").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].reason").value("Ghi nhầm chỉ số"));

        verify(addendumService).list(ENCOUNTER, TestTokens.USER_ID);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = "DOCTOR", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Every role except doctor should get 403 on all three routes")
    void onlyDoctors(Role role) throws Exception {
        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/sign-off").with(TestTokens.access(role))
                        .contentType(MediaType.APPLICATION_JSON).content(SIGN_OFF_BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/addenda").with(TestTokens.access(role))
                        .contentType(MediaType.APPLICATION_JSON).content(ADDENDUM_BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/encounters/" + ENCOUNTER + "/addenda").with(TestTokens.access(role)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(signOffService, addendumService);
    }

    @Test
    @DisplayName("Without a token every route should be 401")
    void unauthenticated() throws Exception {
        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/sign-off")
                        .contentType(MediaType.APPLICATION_JSON).content(SIGN_OFF_BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/encounters/" + ENCOUNTER + "/addenda"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(signOffService, addendumService);
    }
}
