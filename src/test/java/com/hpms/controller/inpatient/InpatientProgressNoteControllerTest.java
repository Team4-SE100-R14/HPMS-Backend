package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.ProgressNoteResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.service.inpatient.InpatientProgressNoteService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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

@ControllerSliceTest(InpatientProgressNoteController.class)
class InpatientProgressNoteControllerTest {

    private static final String URL = "/api/v1/inpatient-records/BA-26-0058/progress-notes";
    private static final String KEY = "0f8b2c4e-9a1d-4c7e";
    private static final String BODY = """
            {"clinicalNarrative":"Bệnh nhân hết sốt, ho giảm, SpO2 96% khí phòng.",
             "assessment":"Đáp ứng tốt với kháng sinh"}""";

    private static final ProgressNoteResponse NOTE = new ProgressNoteResponse(
            "PN-26-0001", "BA-26-0058", Instant.parse("2026-12-05T07:30:00Z"),
            new DoctorSummary("NV-26-0005", "BS. Lê Thu Hà"),
            "Bệnh nhân hết sốt, ho giảm, SpO2 96% khí phòng.", "Đáp ứng tốt với kháng sinh", null, null);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private InpatientProgressNoteService noteService;

    // ------------------------------------------------------------------
    // Charting a note
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A doctor charts a note: 201 with the note, and the key and the caller reach the service")
    void doctorChartsNote() throws Exception {
        when(noteService.recordNote(any(), any(), any(), any())).thenReturn(Idempotent.fresh(NOTE));

        mockMvc.perform(post(URL).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.noteId").value("PN-26-0001"))
                .andExpect(jsonPath("$.data.doctor.staffId").value("NV-26-0005"))
                .andExpect(jsonPath("$.data.assessment").value("Đáp ứng tốt với kháng sinh"));

        verify(noteService).recordNote(eq("BA-26-0058"), any(), eq(KEY), any());
    }

    @Test
    @DisplayName("The same request again is answered 200 and marked as a replay")
    void retryIsAnswered200() throws Exception {
        when(noteService.recordNote(any(), any(), any(), any())).thenReturn(Idempotent.replay(NOTE));

        mockMvc.perform(post(URL).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));
    }

    @Test
    @DisplayName("A narrative of 9 or 2001 characters, or only spaces, is a 400 and the service is not called")
    void narrativeOutOfRange() throws Exception {
        for (String narrative : new String[]{"a".repeat(9), "a".repeat(2001), "          ", ""}) {
            mockMvc.perform(post(URL).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"clinicalNarrative\":\"" + narrative + "\"}")
                            .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(noteService);
    }

    @Test
    @DisplayName("An optional text of 2001 characters is a 400")
    void optionalTextTooLong() throws Exception {
        mockMvc.perform(post(URL).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clinicalNarrative\":\"Bệnh nhân ổn định, tiếp tục theo dõi\","
                                + "\"treatmentAdjustments\":\"" + "a".repeat(2001) + "\"}")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(noteService);
    }

    @Test
    @DisplayName("A refusal of the service is answered with its status and code")
    void refusalsReachTheClient() throws Exception {
        when(noteService.recordNote(any(), any(), any(), any()))
                .thenThrow(new AppException(InpatientErrorCode.INPATIENT_NOT_UNDER_TREATMENT));

        mockMvc.perform(post(URL).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INP_007"));
    }

    @Test
    @DisplayName("A nurse, or any other role, cannot chart: 403")
    void onlyDoctorsChart() throws Exception {
        for (Role role : new Role[]{Role.NURSE, Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN,
                Role.PATIENT}) {
            mockMvc.perform(post(URL).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                            .content(BODY).with(TestTokens.access(role, "DEP_INPATIENT")))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(noteService);
    }

    @Test
    @DisplayName("Without a token charting is a 401")
    void chartingNeedsToken() throws Exception {
        mockMvc.perform(post(URL).header("Idempotency-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(noteService);
    }

    // ------------------------------------------------------------------
    // Reading the history
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A nurse reads the history: the page, its meta, and nothing cacheable")
    void nurseReadsHistory() throws Exception {
        when(noteService.listNotes(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(NOTE), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].noteId").value("PN-26-0001"))
                .andExpect(jsonPath("$.pagination.totalElements").value(1));
    }

    @Test
    @DisplayName("The record and the page asked for are handed to the service")
    void pageReachesService() throws Exception {
        when(noteService.listNotes(any(), any(), any())).thenReturn(Page.empty());

        mockMvc.perform(get(URL).param("page", "2").param("size", "5")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_INPATIENT")))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(noteService).listNotes(any(), eq("BA-26-0058"), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    }

    @Test
    @DisplayName("A page or a size out of range is a 400 and the service is not called")
    void invalidPaging() throws Exception {
        for (String[] invalid : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "101"}}) {
            mockMvc.perform(get(URL).param(invalid[0], invalid[1]).with(TestTokens.access(Role.NURSE, "DEP_INPATIENT")))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(noteService);
    }

    @Test
    @DisplayName("Only nurses and doctors read the history: every other role is refused with 403, no token with 401")
    void onlyNursesAndDoctorsRead() throws Exception {
        for (Role role : new Role[]{Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());

        verifyNoInteractions(noteService);
    }
}
