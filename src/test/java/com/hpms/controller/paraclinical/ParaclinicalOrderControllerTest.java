package com.hpms.controller.paraclinical;

import com.hpms.dto.request.paraclinical.CreateParaclinicalOrderRequest;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.service.paraclinical.Idempotent;
import com.hpms.service.paraclinical.ParaclinicalEventStream;
import com.hpms.service.paraclinical.ParaclinicalOrderService;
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

@ControllerSliceTest(ParaclinicalOrderController.class)
class ParaclinicalOrderControllerTest {

    private static final String ENCOUNTER = "PK-26-0001";
    private static final String ORDER_URL = "/api/v1/encounters/" + ENCOUNTER + "/paraclinical-order";
    private static final String BODY = "{\"provisionalDiagnosis\":\"Nghi ngờ viêm phổi\",\"serviceCodes\":[\"XN-CBC\"]}";
    private static final ParaclinicalOrderResponse ORDER = new ParaclinicalOrderResponse("CLS-26-0001", ENCOUNTER,
            "Nghi ngờ viêm phổi", "PENDING", Instant.parse("2026-11-16T03:00:00Z"), "NV-26-0001", "BS. Nguyễn",
            List.of());

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ParaclinicalOrderService orderService;
    @MockitoBean private ParaclinicalEventStream eventStream;

    @Test
    @DisplayName("Ordering should pass the request and the caller to the service and answer 201 without caching")
    void create() throws Exception {
        when(orderService.create(any(), any(), any())).thenReturn(Idempotent.fresh(ORDER));

        mockMvc.perform(post(ORDER_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderId").value("CLS-26-0001"));

        verify(orderService).create(ENCOUNTER,
                new CreateParaclinicalOrderRequest("Nghi ngờ viêm phổi", List.of("XN-CBC")), TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A blank diagnosis or an empty service list should be refused with 400 before the service is called")
    void validation() throws Exception {
        mockMvc.perform(post(ORDER_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provisionalDiagnosis\":\" \",\"serviceCodes\":[\"XN-CBC\"]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(ORDER_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provisionalDiagnosis\":\"Nghi ngờ viêm phổi\",\"serviceCodes\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Phải chọn ít nhất một dịch vụ cận lâm sàng"));

        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("A refusal of the service should come back with its error code and HTTP status")
    void refusal() throws Exception {
        when(orderService.create(any(), any(), any()))
                .thenThrow(new AppException(ParaclinicalErrorCode.ORDER_ALREADY_EXISTS));

        mockMvc.perform(post(ORDER_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_002"));
    }

    @Test
    @DisplayName("Reading the order should be answered without caching")
    void read() throws Exception {
        when(orderService.get(ENCOUNTER, TestTokens.USER_ID)).thenReturn(ORDER);

        mockMvc.perform(get(ORDER_URL).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = "DOCTOR", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Every role but doctor should be refused with 403 on every route")
    void onlyDoctors(Role role) throws Exception {
        mockMvc.perform(post(ORDER_URL).with(TestTokens.access(role))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ORDER_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/paraclinical/services").with(TestTokens.access(role)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/paraclinical/events").with(TestTokens.access(role)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(orderService, eventStream);
    }

    @Test
    @DisplayName("A request without a token should be refused with 401")
    void anonymous() throws Exception {
        mockMvc.perform(get(ORDER_URL)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Sending the same order again should answer 200 with the replay header instead of 201")
    void replayedOrder() throws Exception {
        when(orderService.create(any(), any(), any())).thenReturn(Idempotent.replay(ORDER));

        mockMvc.perform(post(ORDER_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderId").value("CLS-26-0001"));
    }

    @Test
    @DisplayName("The first answer of an order should not carry the replay header")
    void firstOrderHasNoReplayHeader() throws Exception {
        when(orderService.create(any(), any(), any())).thenReturn(Idempotent.fresh(ORDER));

        mockMvc.perform(post(ORDER_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
    }
}
