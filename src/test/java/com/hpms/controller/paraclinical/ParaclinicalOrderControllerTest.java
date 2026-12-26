package com.hpms.controller.paraclinical;

import com.hpms.dto.request.paraclinical.CreateParaclinicalOrderRequest;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.common.Idempotent;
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
    private static final String ORDERS_URL = "/api/v1/encounters/" + ENCOUNTER + "/paraclinical-orders";
    private static final String ORDER_URL = ORDERS_URL + "/CLS-26-0001";
    private static final String BODY = "{\"provisionalDiagnosis\":\"Nghi ngờ viêm phổi\",\"serviceCodes\":[\"XN-CBC\"]}";
    private static final CreateParaclinicalOrderRequest REQUEST =
            new CreateParaclinicalOrderRequest("Nghi ngờ viêm phổi", List.of("XN-CBC"));
    private static final ParaclinicalOrderResponse ORDER = new ParaclinicalOrderResponse("CLS-26-0001", ENCOUNTER,
            "Nghi ngờ viêm phổi", "PENDING", Instant.parse("2026-11-16T03:00:00Z"), "NV-26-0001", "BS. Nguyễn",
            null, null, List.of());

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ParaclinicalOrderService orderService;
    @MockitoBean private ParaclinicalEventStream eventStream;

    @Test
    @DisplayName("Ordering should pass the request, the idempotency key and the caller to the service and answer 201 uncached")
    void create() throws Exception {
        when(orderService.create(any(), any(), any(), any())).thenReturn(Idempotent.fresh(ORDER));

        mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR)).header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.orderId").value("CLS-26-0001"));

        verify(orderService).create(ENCOUNTER, REQUEST, "key-1", TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Without an Idempotency-Key header the service should receive no key")
    void createWithoutKey() throws Exception {
        when(orderService.create(any(), any(), any(), any())).thenReturn(Idempotent.fresh(ORDER));

        mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated());

        verify(orderService).create(ENCOUNTER, REQUEST, null, TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A key that is too long or has unsafe characters should be refused with 400 before the service is called")
    void keyValidation() throws Exception {
        for (String key : List.of("has space", "semi;colon", "x".repeat(65), "tiếng-việt")) {
            mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR)).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(orderService);

        // a UUID and a 64-character token are fine
        when(orderService.create(any(), any(), any(), any())).thenReturn(Idempotent.fresh(ORDER));
        for (String key : List.of("3f2b8f5e-0c0a-4a39-bd0f-0d2f3a1c9e11", "y".repeat(64))) {
            mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR)).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    @DisplayName("A blank diagnosis or an empty service list should be refused with 400 before the service is called")
    void validation() throws Exception {
        mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provisionalDiagnosis\":\" \",\"serviceCodes\":[\"XN-CBC\"]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provisionalDiagnosis\":\"Nghi ngờ viêm phổi\",\"serviceCodes\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Phải chọn ít nhất một dịch vụ cận lâm sàng"));

        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("A refusal of the service should come back with its error code and HTTP status")
    void refusal() throws Exception {
        when(orderService.create(any(), any(), any(), any()))
                .thenThrow(new AppException(ParaclinicalErrorCode.OPEN_ORDER_EXISTS));

        mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_002"));
    }

    @Test
    @DisplayName("Sending the same order again should answer 200 with the replay header instead of 201")
    void replayedOrder() throws Exception {
        when(orderService.create(any(), any(), any(), any())).thenReturn(Idempotent.replay(ORDER));

        mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderId").value("CLS-26-0001"));
    }

    @Test
    @DisplayName("Listing the orders of an encounter and reading one should be answered uncached")
    void read() throws Exception {
        when(orderService.list(ENCOUNTER, TestTokens.USER_ID)).thenReturn(List.of(ORDER));
        when(orderService.get(ENCOUNTER, "CLS-26-0001", TestTokens.USER_ID)).thenReturn(ORDER);

        mockMvc.perform(get(ORDERS_URL).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("PENDING"));
        mockMvc.perform(get(ORDER_URL).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderId").value("CLS-26-0001"));
    }

    @Test
    @DisplayName("Confirming the results were read should pass the ids and the caller on; a repeat answers with the replay header")
    void acknowledge() throws Exception {
        when(orderService.acknowledge(ENCOUNTER, "CLS-26-0001", TestTokens.USER_ID))
                .thenReturn(Idempotent.fresh(ORDER)).thenReturn(Idempotent.replay(ORDER));

        mockMvc.perform(post(ORDER_URL + "/acknowledge").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        mockMvc.perform(post(ORDER_URL + "/acknowledge").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    @Test
    @DisplayName("Confirming an order that still lacks results should come back as 409 with its code")
    void acknowledgeRefused() throws Exception {
        when(orderService.acknowledge(any(), any(), any()))
                .thenThrow(new AppException(ParaclinicalErrorCode.ORDER_NOT_COMPLETED));

        mockMvc.perform(post(ORDER_URL + "/acknowledge").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CLS_023"));
    }

    @Test
    @DisplayName("Confirming results while examining another patient should come back as 409 with ENC_008")
    void acknowledgeRefusedWhenDoctorAlreadyExamining() throws Exception {
        when(orderService.acknowledge(any(), any(), any()))
                .thenThrow(new AppException(com.hpms.exception.EncounterErrorCode.DOCTOR_ALREADY_EXAMINING));

        mockMvc.perform(post(ORDER_URL + "/acknowledge").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_008"));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = "DOCTOR", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Every role but doctor should be refused with 403 on every route")
    void onlyDoctors(Role role) throws Exception {
        mockMvc.perform(post(ORDERS_URL).with(TestTokens.access(role))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ORDERS_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        mockMvc.perform(get(ORDER_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        mockMvc.perform(post(ORDER_URL + "/acknowledge").with(TestTokens.access(role))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/paraclinical/services").with(TestTokens.access(role)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/paraclinical/events").with(TestTokens.access(role)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(orderService, eventStream);
    }

    @Test
    @DisplayName("A request without a token should be refused with 401")
    void anonymous() throws Exception {
        mockMvc.perform(get(ORDERS_URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(ORDER_URL + "/acknowledge")).andExpect(status().isUnauthorized());
    }
}
