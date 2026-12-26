package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The routes that move a patient to another bed and confirm that a bed is ready again. */
@ControllerSliceTest(BedAllocationController.class)
class BedTransferControllerTest {

    private static final String TRANSFER_URL = "/api/v1/inpatient-records/BA-26-0058/bed-transfer";
    private static final String READY_URL = "/api/v1/beds/Bed-302A/ready";
    private static final String REASON = "Bệnh nhân cần phòng yên tĩnh hơn";
    private static final String BODY = "{\"targetBedId\": \" Bed-302B \", \"reason\": \"  " + REASON + "  \"}";
    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    private static final BedDetailResponse MOVED = new BedDetailResponse("Bed-302B", "302B", BedStatus.OCCUPIED,
            BedCardStatus.INCOMPLETE, "302", "DEP_INPATIENT", "Khoa Nội tổng hợp", "BA-26-0058", "BN-26-0901",
            "Nguyễn Văn An", new DoctorSummary("NV-26-0005", "BS. Lê Thu Hà"), "Viêm phổi", null, 0L, NOW, NOW,
            List.of());
    private static final BedDetailResponse READY = new BedDetailResponse("Bed-302A", "302A", BedStatus.AVAILABLE,
            BedCardStatus.EMPTY, "302", "DEP_INPATIENT", "Khoa Nội tổng hợp", null, null, null, null, null, null,
            null, null, NOW, List.of());

    @Autowired private MockMvc mockMvc;
    @MockitoBean private BedAllocationService allocationService;
    @MockitoBean private BedTransferService transferService;
    @MockitoBean private BedReadinessService readinessService;

    @Test
    @DisplayName("The patient is moved: 201 with the new bed, and the bed and the reason reach the service trimmed")
    void movesThePatient() throws Exception {
        when(transferService.transferBed(any(), eq("BA-26-0058"), eq(null), eq("Bed-302B"), eq(REASON)))
                .thenReturn(Idempotent.fresh(MOVED));

        mockMvc.perform(post(TRANSFER_URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.data.bedId").value("Bed-302B"))
                .andExpect(jsonPath("$.data.inpatientId").value("BA-26-0058"));
    }

    @Test
    @DisplayName("An optional sourceBedId reaches the service trimmed for optimistic source-bed guarding")
    void forwardsTrimmedSourceBedId() throws Exception {
        String bodyWithSource = "{\"sourceBedId\": \" Bed-302A \", \"targetBedId\": \" Bed-302B \", \"reason\": \""
                + REASON + "\"}";
        when(transferService.transferBed(any(), eq("BA-26-0058"), eq("Bed-302A"), eq("Bed-302B"), eq(REASON)))
                .thenReturn(Idempotent.fresh(MOVED));

        mockMvc.perform(post(TRANSFER_URL).contentType(MediaType.APPLICATION_JSON).content(bodyWithSource)
                        .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.bedId").value("Bed-302B"));
    }

    @Test
    @DisplayName("A doctor may move the patient too, and the same request sent again is 200 with Idempotent-Replayed")
    void doctorAndReplay() throws Exception {
        when(transferService.transferBed(any(), eq("BA-26-0058"), eq(null), eq("Bed-302B"), eq(REASON)))
                .thenReturn(Idempotent.replay(MOVED));

        mockMvc.perform(post(TRANSFER_URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    @Test
    @DisplayName("No bed, a blank bed, no reason, a reason under 5 or over 255 characters is a 400")
    void invalidBody() throws Exception {
        String[] bodies = {
                "{\"reason\": \"" + REASON + "\"}",
                "{\"targetBedId\": \" \", \"reason\": \"" + REASON + "\"}",
                "{\"targetBedId\": \"Bed-302B\"}",
                "{\"targetBedId\": \"Bed-302B\", \"reason\": \"     \"}",
                "{\"targetBedId\": \"Bed-302B\", \"reason\": \"abcd\"}",
                "{\"targetBedId\": \"Bed-302B\", \"reason\": \"" + "x".repeat(256) + "\"}",
                "{\"targetBedId\": \"" + "B".repeat(51) + "\", \"reason\": \"" + REASON + "\"}",
                "{\"sourceBedId\": \"" + "S".repeat(51) + "\", \"targetBedId\": \"Bed-302B\", \"reason\": \""
                        + REASON + "\"}"};
        for (String body : bodies) {
            mockMvc.perform(post(TRANSFER_URL).contentType(MediaType.APPLICATION_JSON).content(body)
                            .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(transferService);
    }

    @Test
    @DisplayName("The refusals of the service keep their status and their code")
    void refusalsKeepTheirCode() throws Exception {
        Object[][] cases = {
                {InpatientErrorCode.INPATIENT_NOT_UNDER_TREATMENT, 409, "INP_007"},
                {InpatientErrorCode.BED_NOT_AVAILABLE, 409, "INP_012"},
                {InpatientErrorCode.BED_OUTSIDE_TREATMENT_DEPARTMENT, 422, "INP_014"},
                {InpatientErrorCode.SOURCE_BED_NOT_LINKED, 409, "INP_015"},
                {InpatientErrorCode.TRANSFER_TO_SAME_BED, 422, "INP_017"}};
        for (Object[] refusal : cases) {
            doThrow(new AppException((InpatientErrorCode) refusal[0]))
                    .when(transferService).transferBed(any(), any(), any(), any(), any());

            mockMvc.perform(post(TRANSFER_URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                            .with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                    .andExpect(status().is((Integer) refusal[1]))
                    .andExpect(jsonPath("$.errorCode").value(refusal[2]));
        }
    }

    @Test
    @DisplayName("A bed is made ready: 200 with the free bed, and nothing is cached")
    void bedBecomesReady() throws Exception {
        when(readinessService.markReady(any(), eq("Bed-302A"))).thenReturn(READY);

        mockMvc.perform(post(READY_URL).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.bedId").value("Bed-302A"))
                .andExpect(jsonPath("$.data.bedStatus").value("AVAILABLE"));
    }

    @Test
    @DisplayName("A bed that is not in maintenance is 409 with INP_016, and an unknown one 404 with INP_010")
    void readyRefusals() throws Exception {
        when(readinessService.markReady(any(), eq("Bed-302A")))
                .thenThrow(new AppException(InpatientErrorCode.BED_NOT_IN_MAINTENANCE));
        when(readinessService.markReady(any(), eq("Bed-999")))
                .thenThrow(new AppException(InpatientErrorCode.BED_NOT_FOUND));

        mockMvc.perform(post(READY_URL).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INP_016"));
        mockMvc.perform(post("/api/v1/beds/Bed-999/ready").with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("INP_010"));
    }

    @Test
    @DisplayName("Without a token the answer is 401; any role but nurse and doctor is 403")
    void onlyNursesAndDoctors() throws Exception {
        mockMvc.perform(post(TRANSFER_URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(READY_URL)).andExpect(status().isUnauthorized());
        for (Role role : new Role[]{Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            mockMvc.perform(post(TRANSFER_URL).contentType(MediaType.APPLICATION_JSON).content(BODY)
                            .with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(post(READY_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }

        verifyNoInteractions(transferService, readinessService);
    }
}
