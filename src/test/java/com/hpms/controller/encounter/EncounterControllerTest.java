package com.hpms.controller.encounter;

import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.request.encounter.DeactivateAllergyRequest;
import com.hpms.dto.request.encounter.RecordAllergyRequest;
import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.request.encounter.UpdateMedicalHistoryRequest;
import com.hpms.dto.request.encounter.UpdateBloodProfileRequest;
import com.hpms.dto.response.encounter.AddendumResponse;
import com.hpms.dto.response.encounter.BloodProfileResponse;
import com.hpms.dto.response.encounter.CalledEncounterResponse;
import com.hpms.dto.response.encounter.DeactivatedAllergyResponse;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.dto.response.encounter.MedicalHistoryEntryResponse;
import com.hpms.dto.response.encounter.MyEncounterResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.dto.response.encounter.RecordedAllergyResponse;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.enums.AllergySeverity;
import com.hpms.enums.MedicalHistoryStatus;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.service.encounter.AddendumOutcome;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAddendumService;
import com.hpms.service.encounter.EncounterCallService;
import com.hpms.service.encounter.EncounterHealthRecordService;
import com.hpms.service.encounter.EncounterIntakeService;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.encounter.EncounterSignOffService;
import com.hpms.service.encounter.MyEncounterService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
            Instant.parse("2026-11-16T02:00:00Z"));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private EncounterIntakeService intakeService;
    @MockitoBean private EncounterQueueService queueService;
    @MockitoBean private EncounterQueueStream queueStream;
    @MockitoBean private EncounterCallService callService;
    @MockitoBean private EncounterHealthRecordService healthRecordService;
    @MockitoBean private MyEncounterService myEncounterService;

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

    @MockitoBean private EncounterSignOffService signOffService;
    @MockitoBean private EncounterAddendumService addendumService;

    // ------------------------------------------------------------------
    // Reception
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A receptionist registers a visit: 201, the place in the queue, and nothing cacheable")
    void register() throws Exception {
        when(intakeService.receiveIntoQueue(any(CreateEncounterRequest.class), eq(TestTokens.USER_ID))).thenReturn(QUEUED);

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

        verify(intakeService).receiveIntoQueue(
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
        when(intakeService.receiveIntoQueue(any(), any()))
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
        when(queueService.listWaitingQueueItems(any(), any(), any()))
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
        when(queueService.listWaitingQueueItems(any(), any(), any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/v1/encounters/queue").param("department", "DEP_EMERGENCY")
                        .with(TestTokens.access(Role.NURSE, "DEP_EMERGENCY")))
                .andExpect(status().isOk());

        ArgumentCaptor<Caller> viewer = ArgumentCaptor.forClass(Caller.class);
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(queueService).listWaitingQueueItems(viewer.capture(), eq("DEP_EMERGENCY"), page.capture());
        assertThat(viewer.getValue().userId()).isEqualTo(TestTokens.USER_ID);
        assertThat(viewer.getValue().role()).isEqualTo("NURSE");
        assertThat(viewer.getValue().departmentCodes()).containsExactly("DEP_EMERGENCY");
        assertThat(page.getValue().getPageSize()).isEqualTo(20);
    }

    @Test
    @DisplayName("A doctor may read a queue; an admin, a patient and a technician may not")
    void whoMayReadAQueue() throws Exception {
        when(queueService.listWaitingQueueItems(any(), any(), any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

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
        when(queueService.listWaitingQueueItems(any(), any(), any()))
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
        when(queueStream.openQueueStream(any(), any(), any(), any())).thenReturn(new SseEmitter(60_000L));

        mockMvc.perform(get("/api/v1/encounters/queue/stream").header("Last-Event-ID", "41")
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .with(TestTokens.access(Role.NURSE, "DEP_EMERGENCY")))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM));

        ArgumentCaptor<Caller> viewer = ArgumentCaptor.forClass(Caller.class);
        verify(queueStream).openQueueStream(viewer.capture(), any(), any(), eq("41"));
        assertThat(viewer.getValue().role()).isEqualTo("NURSE");
        assertThat(viewer.getValue().departmentCodes()).containsExactly("DEP_EMERGENCY");
    }

    @Test
    @DisplayName("Receptionists, nurses and doctors may open the stream; an admin, a patient and a technician may not")
    void whoMayOpenTheStream() throws Exception {
        when(queueStream.openQueueStream(any(), any(), any(), any())).thenReturn(new SseEmitter(60_000L));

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

    // ------------------------------------------------------------------
    // A doctor calls a patient in
    // ------------------------------------------------------------------

    private static final CalledEncounterResponse CALLED = new CalledEncounterResponse(ENCOUNTER, "IN_PROGRESS",
            "BN-26-0001", "DEP_OUTPATIENT", 3, new CalledEncounterResponse.Doctor("NV-26-0002", "Phan Huỳnh Hùng"),
            Instant.parse("2026-11-25T02:15:42Z"), false);

    @Test
    @DisplayName("A doctor calls a patient in: 200 with the visit in progress and the doctor, and nothing cacheable")
    void callPatient() throws Exception {
        when(callService.callPatient(any(), eq(ENCOUNTER))).thenReturn(CALLED);

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/call")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_OUTPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.encounterId").value(ENCOUNTER))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.patientId").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_OUTPATIENT"))
                .andExpect(jsonPath("$.data.queueNumber").value(3))
                .andExpect(jsonPath("$.data.doctor.staffId").value("NV-26-0002"))
                .andExpect(jsonPath("$.data.doctor.fullName").value("Phan Huỳnh Hùng"))
                .andExpect(jsonPath("$.data.startedAt").value("2026-11-25T02:15:42Z"))
                .andExpect(jsonPath("$.data.notifyFailed").value(false));

        ArgumentCaptor<Caller> caller = ArgumentCaptor.forClass(Caller.class);
        verify(callService).callPatient(caller.capture(), eq(ENCOUNTER));
        assertThat(caller.getValue().userId()).isEqualTo(TestTokens.USER_ID);
        assertThat(caller.getValue().departmentCodes()).containsExactly("DEP_OUTPATIENT");
    }

    @Test
    @DisplayName("A call the service refuses comes back with the error code and its HTTP status")
    void callRefused() throws Exception {
        when(callService.callPatient(any(), eq("PK-26-0001")))
                .thenThrow(new AppException(EncounterErrorCode.ENCOUNTER_ALREADY_TAKEN));
        when(callService.callPatient(any(), eq("PK-26-0002")))
                .thenThrow(new AppException(EncounterErrorCode.DOCTOR_ALREADY_EXAMINING));
        when(callService.callPatient(any(), eq("PK-26-0003")))
                .thenThrow(new AppException(EncounterErrorCode.ENCOUNTER_NOT_WAITING));
        when(callService.callPatient(any(), eq("PK-26-0004")))
                .thenThrow(new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));

        mockMvc.perform(post("/api/v1/encounters/PK-26-0001/call").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_006"))
                .andExpect(jsonPath("$.message").value("Bệnh nhân này đã được bác sĩ khác tiếp nhận."));
        mockMvc.perform(post("/api/v1/encounters/PK-26-0002/call").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_008"));
        mockMvc.perform(post("/api/v1/encounters/PK-26-0003/call").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ENC_007"));
        mockMvc.perform(post("/api/v1/encounters/PK-26-0004/call").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ENC_009"));
    }

    @Test
    @DisplayName("Only a doctor calls a patient in: others get 403, without a token it is 401, and the service is not reached")
    void callOnlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/call").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/call")).andExpect(status().isUnauthorized());

        verifyNoInteractions(callService);
    }

    // ------------------------------------------------------------------
    // The doctor reads the health record of the visit
    // ------------------------------------------------------------------

    private static final ExaminationHealthRecordResponse HEALTH_RECORD = new ExaminationHealthRecordResponse(
            ENCOUNTER, "BN-26-0001", "HSSK-26-0001",
            List.of(new ExaminationHealthRecordResponse.Allergy("DU-26-0001", "Penicillin", "ANAPHYLAXIS", "Sốc phản vệ",
                    LocalDate.of(2026, 1, 5))),
            List.of(new ExaminationHealthRecordResponse.MedicalHistoryItem("TS-26-0001", "I10", "Tăng huyết áp vô căn",
                    LocalDate.of(2026, 3, 1), "Đang dùng amlodipine", "ONGOING", true)));

    @Test
    @DisplayName("A doctor reads the health record of the visit: 200 with allergies and history, nothing cacheable")
    void readHealthRecord() throws Exception {
        when(healthRecordService.read(any(), eq(ENCOUNTER))).thenReturn(HEALTH_RECORD);

        mockMvc.perform(get("/api/v1/encounters/" + ENCOUNTER + "/health-record")
                        .with(TestTokens.access(Role.DOCTOR, "DEP_OUTPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.encounterId").value(ENCOUNTER))
                .andExpect(jsonPath("$.data.patientId").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.healthRecordId").value("HSSK-26-0001"))
                .andExpect(jsonPath("$.data.allergies[0].activeIngredient").value("Penicillin"))
                .andExpect(jsonPath("$.data.allergies[0].severity").value("ANAPHYLAXIS"))
                .andExpect(jsonPath("$.data.allergies[0].manifestation").value("Sốc phản vệ"))
                .andExpect(jsonPath("$.data.allergies[0].recordedDate").value("2026-01-05"))
                .andExpect(jsonPath("$.data.allergies[0].allergyId").value("DU-26-0001"))
                .andExpect(jsonPath("$.data.medicalHistory[0].historyId").value("TS-26-0001"))
                .andExpect(jsonPath("$.data.medicalHistory[0].icd10Code").value("I10"))
                .andExpect(jsonPath("$.data.medicalHistory[0].description").value("Đang dùng amlodipine"))
                .andExpect(jsonPath("$.data.medicalHistory[0].chronicDisease").value(true))
                .andExpect(jsonPath("$.data.medicalHistory[0].conditionName").value("Tăng huyết áp vô căn"))
                .andExpect(jsonPath("$.data.medicalHistory[0].status").value("ONGOING"));

        ArgumentCaptor<Caller> caller = ArgumentCaptor.forClass(Caller.class);
        verify(healthRecordService).read(caller.capture(), eq(ENCOUNTER));
        assertThat(caller.getValue().userId()).isEqualTo(TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A read the service refuses comes back with the error code and its HTTP status")
    void readHealthRecordRefused() throws Exception {
        when(healthRecordService.read(any(), eq("PK-26-0001")))
                .thenThrow(new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED));
        when(healthRecordService.read(any(), eq("PK-26-0002")))
                .thenThrow(new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        when(healthRecordService.read(any(), eq("PK-26-0003")))
                .thenThrow(new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));

        mockMvc.perform(get("/api/v1/encounters/PK-26-0001/health-record").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CLI_004"));
        mockMvc.perform(get("/api/v1/encounters/PK-26-0002/health-record").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("CLI_001"));
        mockMvc.perform(get("/api/v1/encounters/PK-26-0003/health-record").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ENC_009"));
    }

    @Test
    @DisplayName("Only a doctor reads the health record of a visit: others get 403, without a token it is 401, and the service is not reached")
    void readHealthRecordOnlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(get("/api/v1/encounters/" + ENCOUNTER + "/health-record").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/encounters/" + ENCOUNTER + "/health-record")).andExpect(status().isUnauthorized());

        verifyNoInteractions(healthRecordService);
    }

    @Test
    @DisplayName("A doctor records an allergy: 201 with the saved entry, nothing cacheable")
    void recordAllergy() throws Exception {
        when(healthRecordService.recordAllergy(any(), eq(ENCOUNTER), any())).thenReturn(new RecordedAllergyResponse(
                "DU-26-0001", "Penicillin", "SEVERE", "Khó thở", LocalDate.of(2026, 11, 26), false));

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/health-record/allergies")
                        .with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"activeIngredient": "Penicillin", "severity": "SEVERE",
                                 "clinicalManifestation": "Khó thở", "recordedDate": "2026-11-26"}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.allergyId").value("DU-26-0001"))
                .andExpect(jsonPath("$.data.matchesFormulary").value(false));

        verify(healthRecordService).recordAllergy(any(), eq(ENCOUNTER), eq(new RecordAllergyRequest("Penicillin",
                AllergySeverity.SEVERE, "Khó thở", LocalDate.of(2026, 11, 26))));
    }

    @Test
    @DisplayName("A doctor records a condition: 201 with the saved entry and whether it is chronic")
    void recordMedicalHistory() throws Exception {
        when(healthRecordService.recordMedicalHistory(any(), eq(ENCOUNTER), any())).thenReturn(
                new MedicalHistoryEntryResponse("TS-26-0001", "E11", "Đái tháo đường type 2",
                        LocalDate.of(2024, 5, 2), null, "ONGOING", true));

        mockMvc.perform(post("/api/v1/encounters/" + ENCOUNTER + "/health-record/medical-histories")
                        .with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"icd10Code": "E11", "diagnosisDate": "2024-05-02", "status": "ONGOING"}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.historyId").value("TS-26-0001"))
                .andExpect(jsonPath("$.data.chronicDisease").value(true));
    }

    @Test
    @DisplayName("An entry with a missing or unknown value is refused before it reaches the service")
    void invalidHealthRecordEntries() throws Exception {
        String healthRecordUrl = "/api/v1/encounters/" + ENCOUNTER + "/health-record";
        for (String body : List.of("{\"severity\": \"MILD\"}", "{\"activeIngredient\": \"Aspirin\"}",
                "{\"activeIngredient\": \"Aspirin\", \"severity\": \"VERY_BAD\"}")) {
            mockMvc.perform(post(healthRecordUrl + "/allergies").with(TestTokens.access(Role.DOCTOR))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        for (String body : List.of("{\"icd10Code\": \"E11\", \"status\": \"ONGOING\"}",
                "{\"icd10Code\": \"E11\", \"diagnosisDate\": \"2024-05-02\"}",
                "{\"icd10Code\": \"E11\", \"diagnosisDate\": \"2024-05-02\", \"status\": \"CURED\"}")) {
            mockMvc.perform(post(healthRecordUrl + "/medical-histories").with(TestTokens.access(Role.DOCTOR))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(healthRecordService);
    }

    @Test
    @DisplayName("A doctor changes the status of a condition, and stops an allergy with a reason: 200, nothing cacheable")
    void changeHealthRecordEntries() throws Exception {
        when(healthRecordService.updateMedicalHistory(any(), eq(ENCOUNTER), eq("TS-26-0001"),
                eq(new UpdateMedicalHistoryRequest(MedicalHistoryStatus.TREATED, null)))).thenReturn(
                new MedicalHistoryEntryResponse("TS-26-0001", "J18", "Viêm phổi", LocalDate.of(2026, 5, 2), null,
                        "TREATED", false));
        when(healthRecordService.deactivateAllergy(any(), eq(ENCOUNTER), eq("DU-26-0001"),
                eq(new DeactivateAllergyRequest("Nhập nhầm hoạt chất")))).thenReturn(
                new DeactivatedAllergyResponse("DU-26-0001", "Amoxicillin", Instant.parse("2026-12-16T03:00:00Z")));
        String healthRecordUrl = "/api/v1/encounters/" + ENCOUNTER + "/health-record";

        mockMvc.perform(patch(healthRecordUrl + "/medical-histories/TS-26-0001").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"TREATED\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.status").value("TREATED"));
        mockMvc.perform(post(healthRecordUrl + "/allergies/DU-26-0001/deactivate")
                        .with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Nhập nhầm hoạt chất\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.allergyId").value("DU-26-0001"));
    }

    @Test
    @DisplayName("Stopping an allergy needs a reason, an unknown status is refused, and other roles get 403")
    void refusedHealthRecordChanges() throws Exception {
        String healthRecordUrl = "/api/v1/encounters/" + ENCOUNTER + "/health-record";
        mockMvc.perform(post(healthRecordUrl + "/allergies/DU-26-0001/deactivate")
                        .with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \" \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch(healthRecordUrl + "/medical-histories/TS-26-0001").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"CURED\"}"))
                .andExpect(status().isBadRequest());
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PATIENT)) {
            mockMvc.perform(patch(healthRecordUrl + "/medical-histories/TS-26-0001").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"TREATED\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post(healthRecordUrl + "/allergies/DU-26-0001/deactivate").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"Nhầm\"}"))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(healthRecordService);
    }

    @Test
    @DisplayName("Only a doctor adds to a health record: every other role gets 403")
    void healthRecordEntriesOnlyForDoctors() throws Exception {
        String healthRecordUrl = "/api/v1/encounters/" + ENCOUNTER + "/health-record";
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(post(healthRecordUrl + "/allergies").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"activeIngredient\": \"Aspirin\", \"severity\": \"MILD\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post(healthRecordUrl + "/medical-histories").with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"icd10Code\": \"E11\", \"diagnosisDate\": \"2024-05-02\", "
                                    + "\"status\": \"ONGOING\"}"))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(healthRecordService);
    }

    // ------------------------------------------------------------------
    // The visits a doctor has open
    // ------------------------------------------------------------------

    private static final List<MyEncounterResponse> MINE = List.of(
            new MyEncounterResponse("PK-26-0128", "IN_PROGRESS",
                    new MyEncounterResponse.Patient("BN-26-0001", "Nguyễn Văn An", 41, "MALE"),
                    "Sốt cao liên tục 3 ngày", 3, "DEP_OUTPATIENT", Instant.parse("2026-11-26T02:15:42Z"), null),
            new MyEncounterResponse("PK-26-0120", "AWAITING_LAB",
                    new MyEncounterResponse.Patient("BN-26-0002", "Trần Thị Bích", 28, "FEMALE"),
                    "Đau bụng", 1, "DEP_OUTPATIENT", Instant.parse("2026-11-26T01:30:00Z"), null));

    @Test
    @DisplayName("A doctor lists the visits they have open: 200 with the patient and the status, nothing cacheable")
    void listMine() throws Exception {
        when(myEncounterService.listOpen(any())).thenReturn(MINE);

        mockMvc.perform(get("/api/v1/encounters/mine").with(TestTokens.access(Role.DOCTOR, "DEP_OUTPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].encounterId").value("PK-26-0128"))
                .andExpect(jsonPath("$.data[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data[0].patient.patientId").value("BN-26-0001"))
                .andExpect(jsonPath("$.data[0].patient.fullName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.data[0].patient.age").value(41))
                .andExpect(jsonPath("$.data[0].patient.gender").value("MALE"))
                .andExpect(jsonPath("$.data[0].chiefComplaint").value("Sốt cao liên tục 3 ngày"))
                .andExpect(jsonPath("$.data[0].queueNumber").value(3))
                .andExpect(jsonPath("$.data[0].departmentCode").value("DEP_OUTPATIENT"))
                .andExpect(jsonPath("$.data[0].startedAt").value("2026-11-26T02:15:42Z"))
                .andExpect(jsonPath("$.data[1].status").value("AWAITING_LAB"));

        ArgumentCaptor<Caller> caller = ArgumentCaptor.forClass(Caller.class);
        verify(myEncounterService).listOpen(caller.capture());
        assertThat(caller.getValue().userId()).isEqualTo(TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A doctor with no open visit gets 200 and an empty list")
    void listMineEmpty() throws Exception {
        when(myEncounterService.listOpen(any())).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/encounters/mine").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("An account without a staff profile is refused with ENC_009 and 403")
    void listMineWithoutStaffProfile() throws Exception {
        when(myEncounterService.listOpen(any())).thenThrow(new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));

        mockMvc.perform(get("/api/v1/encounters/mine").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ENC_009"));
    }

    @Test
    @DisplayName("Only a doctor lists their open visits: others get 403, without a token it is 401, and the service is not reached")
    void listMineOnlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(get("/api/v1/encounters/mine").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/encounters/mine")).andExpect(status().isUnauthorized());

        verifyNoInteractions(myEncounterService);
    }

    @Test
    @DisplayName("A doctor can update ABO blood type and Rh factor; invalid enums return 400 without calling service")
    void updateBloodProfile() throws Exception {
        when(healthRecordService.updateBloodProfile(any(), eq(ENCOUNTER),
                eq(new UpdateBloodProfileRequest("AB", "Rh-"))))
                .thenReturn(new BloodProfileResponse("HSSK-26-0001", "AB", "Rh-"));

        mockMvc.perform(patch("/api/v1/encounters/" + ENCOUNTER + "/health-record/blood-profile")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bloodType\":\"AB\",\"rhFactor\":\"Rh-\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.healthRecordId").value("HSSK-26-0001"))
                .andExpect(jsonPath("$.data.bloodType").value("AB"))
                .andExpect(jsonPath("$.data.rhFactor").value("Rh-"));

        mockMvc.perform(patch("/api/v1/encounters/" + ENCOUNTER + "/health-record/blood-profile")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bloodType\":\"INVALID\",\"rhFactor\":\"Rh+\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));

        mockMvc.perform(patch("/api/v1/encounters/" + ENCOUNTER + "/health-record/blood-profile")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bloodType\":\"A\",\"rhFactor\":\"POS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));
    }
}
