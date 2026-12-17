package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.service.inpatient.BedAllocationService;
import com.hpms.service.inpatient.BedReadinessService;
import com.hpms.service.inpatient.BedTransferService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(BedAllocationController.class)
class BedAllocationControllerTest {

    private static final String AVAILABLE_URL = "/api/v1/beds/available";
    private static final String ALLOCATION_URL = "/api/v1/inpatient-records/BA-26-0058/bed-allocation";
    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    private static final BedCardResponse FREE_CARD = new BedCardResponse("Bed-302A", "302A", BedStatus.AVAILABLE,
            BedCardStatus.EMPTY, null, null, null, null, List.of());

    private static final BedDetailResponse DETAIL = new BedDetailResponse("Bed-302A", "302A", BedStatus.OCCUPIED,
            BedCardStatus.INCOMPLETE, "302", "DEP_INPATIENT", "Khoa Nội tổng hợp", "BA-26-0058", "BN-26-0901",
            "Nguyễn Văn An", new DoctorSummary("NV-26-0005", "BS. Lê Thu Hà"), "Viêm phổi", null, 0L, NOW, NOW,
            List.of());

    @Autowired private MockMvc mockMvc;
    @MockitoBean private BedAllocationService allocationService;
    @MockitoBean private BedTransferService transferService;
    @MockitoBean private BedReadinessService readinessService;

    @Test
    @DisplayName("A nurse reads the free beds of the department of a patient; nothing is cached")
    void listsFreeBeds() throws Exception {
        when(allocationService.listAvailableBeds(any(), eq("BA-26-0058"))).thenReturn(List.of(FREE_CARD));

        mockMvc.perform(get(AVAILABLE_URL).param("inpatientId", " BA-26-0058 ")
                        .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].bedId").value("Bed-302A"))
                .andExpect(jsonPath("$.data[0].cardStatus").value("EMPTY"));
    }

    @Test
    @DisplayName("The record must be named: a missing inpatientId is a 400")
    void inpatientIdIsRequired() throws Exception {
        mockMvc.perform(get(AVAILABLE_URL).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(allocationService);
    }

    @Test
    @DisplayName("A bed is given: 201 with the bed, and the id of the bed reaches the service trimmed")
    void givesTheBed() throws Exception {
        when(allocationService.allocateBed(any(), eq("BA-26-0058"), eq("Bed-302A")))
                .thenReturn(Idempotent.fresh(DETAIL));

        mockMvc.perform(post(ALLOCATION_URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bedId\": \" Bed-302A \"}")
                        .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.bedId").value("Bed-302A"))
                .andExpect(jsonPath("$.data.bedStatus").value("OCCUPIED"))
                .andExpect(jsonPath("$.data.inpatientId").value("BA-26-0058"));
    }

    @Test
    @DisplayName("The same request sent again is 200 with Idempotent-Replayed: true")
    void replayIsOk() throws Exception {
        when(allocationService.allocateBed(any(), eq("BA-26-0058"), eq("Bed-302A")))
                .thenReturn(Idempotent.replay(DETAIL));

        mockMvc.perform(post(ALLOCATION_URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bedId\": \"Bed-302A\"}")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    @Test
    @DisplayName("A body without a bed, or with a blank or a too long one, is a 400 and the service is not called")
    void invalidBody() throws Exception {
        for (String body : new String[]{"{}", "{\"bedId\": \"  \"}", "{\"bedId\": \"" + "B".repeat(51) + "\"}"}) {
            mockMvc.perform(post(ALLOCATION_URL).contentType(MediaType.APPLICATION_JSON).content(body)
                            .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(allocationService);
    }

    @Test
    @DisplayName("The refusals of the service keep their status and their code")
    void refusalsKeepTheirCode() throws Exception {
        when(allocationService.allocateBed(any(), any(), eq("Bed-TAKEN")))
                .thenThrow(new AppException(InpatientErrorCode.BED_NOT_AVAILABLE));
        when(allocationService.allocateBed(any(), any(), eq("Bed-WAIT")))
                .thenThrow(new AppException(InpatientErrorCode.INPATIENT_NOT_WAITING_FOR_BED));
        when(allocationService.allocateBed(any(), any(), eq("Bed-OTHER")))
                .thenThrow(new AppException(InpatientErrorCode.BED_OUTSIDE_TREATMENT_DEPARTMENT));

        expectRefusal("Bed-TAKEN", 409, "INP_012");
        expectRefusal("Bed-WAIT", 409, "INP_013");
        expectRefusal("Bed-OTHER", 422, "INP_014");
    }

    @Test
    @DisplayName("Only nurses and doctors give a bed: an admin and a patient are refused")
    void otherRolesAreRefused() throws Exception {
        for (Role role : new Role[]{Role.ADMIN, Role.PATIENT}) {
            mockMvc.perform(post(ALLOCATION_URL).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"bedId\": \"Bed-302A\"}").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(AVAILABLE_URL).param("inpatientId", "BA-26-0058").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(allocationService);
    }

    private void expectRefusal(String bedId, int httpStatus, String code) throws Exception {
        mockMvc.perform(post(ALLOCATION_URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bedId\": \"" + bedId + "\"}")
                        .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.errorCode").value(code));
        verify(allocationService).allocateBed(any(), any(), eq(bedId));
    }
}
