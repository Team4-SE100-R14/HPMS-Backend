package com.hpms.controller.encounter;

import com.hpms.dto.request.encounter.CodeRedRequest;
import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.encounter.CodeRedResponse;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.dto.response.encounter.UnidentifiedCodeRedResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.service.encounter.CodeRedIdentityService;
import com.hpms.service.encounter.CodeRedService;
import com.hpms.service.encounter.EncounterIntakeService;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(EncounterController.class)
class EncounterControllerTest {

    private static final String BODY = "{\"patientId\":\"BN-26-0001\",\"chiefComplaint\":\"Sốt cao liên tục 3 ngày\","
            + "\"acuityCategory\":\"NON_EMERGENCY\"}";
    private static final EncounterQueuedResponse QUEUED = new EncounterQueuedResponse("PK-26-0001", "BN-26-0001",
            "DEP_OUTPATIENT", "Khoa Khám ngoại trú", "NON_EMERGENCY", 2, 3, "WAITING",
            Instant.parse("2026-11-16T02:00:00Z"), false);
    private static final QueueItemResponse ITEM = new QueueItemResponse("PK-26-0001", "BN-26-0001", "Nguyễn Văn An",
            41, "MALE", "Sốt cao", 2, 3, LocalDate.of(2026, 11, 16), "DEP_OUTPATIENT", "WAITING",
            Instant.parse("2026-11-16T02:00:00Z"), false);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private EncounterIntakeService intakeService;
    @MockitoBean private EncounterQueueService queueService;
    @MockitoBean private EncounterQueueStream queueStream;
    @MockitoBean private CodeRedService codeRedService;
    @MockitoBean private CodeRedIdentityService identityService;

    // ------------------------------------------------------------------
    // Reception
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A receptionist registers a visit: 201, the place in the queue, and nothing cacheable")
    void register() throws Exception {
        when(intakeService.register(any(CreateEncounterRequest.class), eq(TestTokens.USER_ID))).thenReturn(QUEUED);

        mockMvc.perform(post("/api/v1/encounters").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Tiếp nhận thành công"))
                .andExpect(jsonPath("$.data.encounterId").value("PK-26-0001"))
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_OUTPATIENT"))
                .andExpect(jsonPath("$.data.priorityLevel").value(2))
                .andExpect(jsonPath("$.data.queueNumber").value(3))
                .andExpect(jsonPath("$.data.notifyFailed").value(false));

        verify(intakeService).register(
                new CreateEncounterRequest("BN-26-0001", "Sốt cao liên tục 3 ngày", "NON_EMERGENCY"),
                TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Nobody but a receptionist registers a visit: a nurse, a doctor, an admin and a patient get 403")
    void onlyTheFrontDeskRegisters() throws Exception {
        for (Role role : List.of(Role.NURSE, Role.DOCTOR, Role.ADMIN, Role.PATIENT, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(post("/api/v1/encounters").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(intakeService);
    }

    @Test
    @DisplayName("Without a token registering is 401")
    void registerNeedsAToken() throws Exception {
        mockMvc.perform(post("/api/v1/encounters").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(intakeService);
    }

    @Test
    @DisplayName("A missing or short reason, or any other classification, is a validation error and never reaches the service")
    void registerValidation() throws Exception {
        String[] bodies = {
                "{\"patientId\":\"BN-26-0001\",\"chiefComplaint\":\"\",\"acuityCategory\":\"EMERGENCY\"}",
                "{\"patientId\":\"BN-26-0001\",\"chiefComplaint\":\"ab\",\"acuityCategory\":\"EMERGENCY\"}",
                "{\"patientId\":\"BN-26-0001\",\"chiefComplaint\":\"Ho kéo dài\"}",
                "{\"patientId\":\"BN-26-0001\",\"chiefComplaint\":\"Ho kéo dài\",\"acuityCategory\":\"URGENT\"}",
                "{\"chiefComplaint\":\"Ho kéo dài\",\"acuityCategory\":\"EMERGENCY\"}"
        };
        for (String body : bodies) {
            mockMvc.perform(post("/api/v1/encounters").with(TestTokens.access(Role.RECEPTIONIST))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("SYS_002"));
        }
        verifyNoInteractions(intakeService);
    }

    @Test
    @DisplayName("A patient who already waits is a 409 with the code of the reception")
    void openEncounterIsAConflict() throws Exception {
        when(intakeService.register(any(), any()))
                .thenThrow(new AppException(EncounterErrorCode.OPEN_ENCOUNTER_EXISTS));

        mockMvc.perform(post("/api/v1/encounters").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_001"));
    }

    // ------------------------------------------------------------------
    // Queue
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A receptionist reads the queues: waiting visits with a page and nothing cacheable")
    void queueForAReceptionist() throws Exception {
        when(queueService.list(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(ITEM), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/encounters/queue").with(TestTokens.access(Role.RECEPTIONIST)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].encounterId").value("PK-26-0001"))
                .andExpect(jsonPath("$.data[0].queueNumber").value(3))
                .andExpect(jsonPath("$.data[0].patientName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.data[0].patientAge").value(41))
                .andExpect(jsonPath("$.data[0].status").value("WAITING"))
                .andExpect(jsonPath("$.data[0].patientDateOfBirth").doesNotExist())
                .andExpect(jsonPath("$.data[0].acuityCategory").doesNotExist())
                .andExpect(jsonPath("$.data[0].departmentName").doesNotExist())
                .andExpect(jsonPath("$.data[0].citizenId").doesNotExist())
                .andExpect(jsonPath("$.data[0].phoneNumber").doesNotExist())
                .andExpect(jsonPath("$.pagination.totalElements").value(1));
    }

    @Test
    @DisplayName("A nurse is passed on with the departments of the token, and the requested department")
    void queueForANurse() throws Exception {
        when(queueService.list(any(), any(), any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/v1/encounters/queue").param("department", "DEP_EMERGENCY")
                        .with(TestTokens.access(Role.NURSE, "DEP_EMERGENCY")))
                .andExpect(status().isOk());

        ArgumentCaptor<QueueViewer> viewer = ArgumentCaptor.forClass(QueueViewer.class);
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(queueService).list(viewer.capture(), eq("DEP_EMERGENCY"), page.capture());
        assertThat(viewer.getValue().userId()).isEqualTo(TestTokens.USER_ID);
        assertThat(viewer.getValue().role()).isEqualTo("NURSE");
        assertThat(viewer.getValue().departmentIds()).containsExactly("DEP_EMERGENCY");
        assertThat(page.getValue().getPageSize()).isEqualTo(20);
    }

    @Test
    @DisplayName("A doctor may read a queue; an admin, a patient and a technician may not")
    void whoMayReadAQueue() throws Exception {
        when(queueService.list(any(), any(), any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/v1/encounters/queue").with(TestTokens.access(Role.DOCTOR, "DEP_OUTPATIENT")))
                .andExpect(status().isOk());
        for (Role role : List.of(Role.ADMIN, Role.PATIENT, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get("/api/v1/encounters/queue").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/encounters/queue")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A queue of another department is the 403 of the service")
    void queueOfAnotherDepartment() throws Exception {
        when(queueService.list(any(), any(), any()))
                .thenThrow(new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN));

        mockMvc.perform(get("/api/v1/encounters/queue").param("department", "DEP_OUTPATIENT")
                        .with(TestTokens.access(Role.NURSE, "DEP_EMERGENCY")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ENC_005"));
    }

    @Test
    @DisplayName("A page outside the limits is refused before the service is asked")
    void queuePagingLimits() throws Exception {
        for (String[] pair : new String[][]{{"-1", "20"}, {"0", "0"}, {"0", "101"}}) {
            mockMvc.perform(get("/api/v1/encounters/queue").param("page", pair[0]).param("size", pair[1])
                            .with(TestTokens.access(Role.RECEPTIONIST)))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(queueService);
    }

    // ------------------------------------------------------------------
    // Real-time stream
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A nurse opens the stream: an event stream that proxies must not buffer, with her departments and the last event id")
    void stream() throws Exception {
        when(queueStream.subscribe(any(), any(), any())).thenReturn(new SseEmitter(60_000L));

        mockMvc.perform(get("/api/v1/encounters/queue/stream").header("Last-Event-ID", "41")
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .with(TestTokens.access(Role.NURSE, "DEP_EMERGENCY")))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM));

        ArgumentCaptor<QueueViewer> viewer = ArgumentCaptor.forClass(QueueViewer.class);
        verify(queueStream).subscribe(viewer.capture(), any(), eq("41"));
        assertThat(viewer.getValue().role()).isEqualTo("NURSE");
        assertThat(viewer.getValue().departmentIds()).containsExactly("DEP_EMERGENCY");
    }

    @Test
    @DisplayName("Receptionists, nurses and doctors may open the stream; an admin, a patient and a technician may not")
    void whoMayOpenTheStream() throws Exception {
        when(queueStream.subscribe(any(), any(), any())).thenReturn(new SseEmitter(60_000L));

        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.DOCTOR)) {
            mockMvc.perform(get("/api/v1/encounters/queue/stream").accept(MediaType.TEXT_EVENT_STREAM)
                            .with(TestTokens.access(role, "DEP_OUTPATIENT")))
                    .andExpect(request().asyncStarted());
        }
        for (Role role : List.of(Role.ADMIN, Role.PATIENT, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get("/api/v1/encounters/queue/stream").accept(MediaType.TEXT_EVENT_STREAM)
                            .with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/encounters/queue/stream").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------
    // Code Red
    // ------------------------------------------------------------------

    private static final String CODE_RED_BODY = "{\"patientCondition\":\"Ngưng tim, ngưng thở tối khẩn\"}";
    private static final CodeRedResponse CODE_RED = new CodeRedResponse("PK-26-0103", "BN-26-0450", "CODE RED - 0450",
            "Ngưng tim, ngưng thở tối khẩn", "DEP_EMERGENCY", 3, 1, "WAITING",
            Instant.parse("2026-11-16T02:41:07Z"), false);

    @Test
    @DisplayName("A receptionist starts a Code Red visit: 201 with the temporary patient and the place in the queue")
    void codeRed() throws Exception {
        when(codeRedService.activate(any(CodeRedRequest.class), any(QueueViewer.class))).thenReturn(CODE_RED);

        mockMvc.perform(post("/api/v1/encounters/code-red").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(CODE_RED_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Đã kích hoạt Code Red"))
                .andExpect(jsonPath("$.data.encounterId").value("PK-26-0103"))
                .andExpect(jsonPath("$.data.temporaryName").value("CODE RED - 0450"))
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_EMERGENCY"))
                .andExpect(jsonPath("$.data.priorityLevel").value(1))
                .andExpect(jsonPath("$.data.notifyFailed").value(false));

        ArgumentCaptor<QueueViewer> starter = ArgumentCaptor.forClass(QueueViewer.class);
        verify(codeRedService).activate(eq(new CodeRedRequest("Ngưng tim, ngưng thở tối khẩn")), starter.capture());
        assertThat(starter.getValue().userId()).isEqualTo(TestTokens.USER_ID);
        assertThat(starter.getValue().role()).isEqualTo("RECEPTIONIST");
    }

    @Test
    @DisplayName("A nurse may start a Code Red visit; the service checks her department")
    void codeRedByANurse() throws Exception {
        when(codeRedService.activate(any(CodeRedRequest.class), any(QueueViewer.class))).thenReturn(CODE_RED);

        mockMvc.perform(post("/api/v1/encounters/code-red").with(TestTokens.access(Role.NURSE, "DEP_EMERGENCY"))
                        .contentType(MediaType.APPLICATION_JSON).content(CODE_RED_BODY))
                .andExpect(status().isCreated());

        ArgumentCaptor<QueueViewer> starter = ArgumentCaptor.forClass(QueueViewer.class);
        verify(codeRedService).activate(any(CodeRedRequest.class), starter.capture());
        assertThat(starter.getValue().departmentIds()).containsExactly("DEP_EMERGENCY");
    }

    @Test
    @DisplayName("A doctor, an admin, a patient and a technician cannot start a Code Red visit")
    void codeRedIsForTheFrontLineOnly() throws Exception {
        for (Role role : List.of(Role.DOCTOR, Role.ADMIN, Role.PATIENT, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(post("/api/v1/encounters/code-red").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content(CODE_RED_BODY))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(codeRedService);
    }

    @Test
    @DisplayName("Without a token a Code Red visit cannot be started")
    void codeRedNeedsAToken() throws Exception {
        mockMvc.perform(post("/api/v1/encounters/code-red").contentType(MediaType.APPLICATION_JSON)
                        .content(CODE_RED_BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(codeRedService);
    }

    @Test
    @DisplayName("The condition of the patient is required: a missing, empty or too short one never reaches the service")
    void codeRedValidation() throws Exception {
        for (String body : new String[]{"{}", "{\"patientCondition\":\"\"}", "{\"patientCondition\":\"  \"}",
                "{\"patientCondition\":\"ab\"}"}) {
            mockMvc.perform(post("/api/v1/encounters/code-red").with(TestTokens.access(Role.RECEPTIONIST))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(codeRedService);
    }

    @Test
    @DisplayName("Starting too many Code Red visits is refused with ENC_006 and 429")
    void codeRedRateLimited() throws Exception {
        when(codeRedService.activate(any(CodeRedRequest.class), any(QueueViewer.class)))
                .thenThrow(new AppException(EncounterErrorCode.CODE_RED_RATE_LIMITED));

        mockMvc.perform(post("/api/v1/encounters/code-red").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(CODE_RED_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("ENC_006"));
    }

    // ------------------------------------------------------------------
    // After Code Red: who is still unknown, and entering the identity
    // ------------------------------------------------------------------

    private static final String IDENTITY_BODY = "{\"fullName\":\"Nguyễn Văn An\",\"dateOfBirth\":\"1985-08-15\","
            + "\"gender\":\"MALE\",\"phoneNumber\":\"0901234567\",\"emergencyContactName\":\"Nguyễn Thị Bình\","
            + "\"emergencyContactPhone\":\"0912345678\",\"citizenId\":\"079085012345\"}";

    @Test
    @DisplayName("The cases waiting for an identity are listed with their paging and nothing cacheable")
    void unidentifiedList() throws Exception {
        UnidentifiedCodeRedResponse item = new UnidentifiedCodeRedResponse("PK-26-0103", "BN-26-0450",
                "CODE RED - 0450", 3, LocalDate.of(2026, 11, 16), "WAITING", "Ngưng tim",
                Instant.parse("2026-11-16T02:41:07Z"), 5, Instant.parse("2026-11-16T14:41:07Z"), false);
        when(identityService.listUnidentified(any(QueueViewer.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(item), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/encounters/code-red/unidentified").with(TestTokens.access(Role.RECEPTIONIST)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].encounterId").value("PK-26-0103"))
                .andExpect(jsonPath("$.data[0].temporaryName").value("CODE RED - 0450"))
                .andExpect(jsonPath("$.data[0].waitingHours").value(5))
                .andExpect(jsonPath("$.data[0].identityDueAt").value("2026-11-16T14:41:07Z"))
                .andExpect(jsonPath("$.data[0].overdue").value(false))
                .andExpect(jsonPath("$.pagination.totalElements").value(1));
    }

    @Test
    @DisplayName("A nurse may read the list, a doctor, an admin and a patient get 403, and a bad page size is refused")
    void unidentifiedListPermissionsAndPaging() throws Exception {
        when(identityService.listUnidentified(any(QueueViewer.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/v1/encounters/code-red/unidentified").with(TestTokens.access(Role.NURSE, "DEP_EMERGENCY")))
                .andExpect(status().isOk());
        for (Role role : List.of(Role.DOCTOR, Role.ADMIN, Role.PATIENT)) {
            mockMvc.perform(get("/api/v1/encounters/code-red/unidentified").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/encounters/code-red/unidentified?size=101")
                        .with(TestTokens.access(Role.RECEPTIONIST)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("A receptionist enters the identity of a Code Red patient: 200 with the masked summary")
    void completeIdentity() throws Exception {
        PatientSummaryResponse summary = new PatientSummaryResponse("BN-26-0450", "HSSK-26-0450", "Nguyễn Văn An",
                LocalDate.of(1985, 8, 15), "MALE", "079******345", "090****567", LocalDate.of(2026, 11, 16));
        when(identityService.completeIdentity(eq("PK-26-0103"), any(RegisterPatientRequest.class), eq(TestTokens.USER_ID)))
                .thenReturn(summary);

        mockMvc.perform(put("/api/v1/encounters/code-red/PK-26-0103/identity")
                        .with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(IDENTITY_BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Đã bổ sung danh tính bệnh nhân"))
                .andExpect(jsonPath("$.data.patientId").value("BN-26-0450"))
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.data.citizenIdMasked").value("079******345"));
    }

    @Test
    @DisplayName("Only a receptionist enters an identity; an invalid one never reaches the service")
    void completeIdentityPermissionsAndValidation() throws Exception {
        for (Role role : List.of(Role.NURSE, Role.DOCTOR, Role.ADMIN, Role.PATIENT)) {
            mockMvc.perform(put("/api/v1/encounters/code-red/PK-26-0103/identity").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content(IDENTITY_BODY))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(put("/api/v1/encounters/code-red/PK-26-0103/identity")
                        .with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fullName\":\"Nguyễn Văn An\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(identityService);
    }

    @Test
    @DisplayName("An identity that was entered already is ENC_007 and 409")
    void identityAlreadyCompleted() throws Exception {
        when(identityService.completeIdentity(anyString(), any(RegisterPatientRequest.class), anyString()))
                .thenThrow(new AppException(EncounterErrorCode.IDENTITY_ALREADY_COMPLETED));

        mockMvc.perform(put("/api/v1/encounters/code-red/PK-26-0103/identity")
                        .with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(IDENTITY_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_007"));
    }
}
