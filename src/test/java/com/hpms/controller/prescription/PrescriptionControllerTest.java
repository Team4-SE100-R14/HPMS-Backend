package com.hpms.controller.prescription;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.prescription.SafetyCheckRequest;
import com.hpms.dto.request.prescription.SavePrescriptionRequest;
import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.dto.response.prescription.PrescriptionWorkspaceResponse;
import com.hpms.dto.response.prescription.SafetyCheckResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.PrescriptionErrorCode;
import com.hpms.service.encounter.Caller;
import com.hpms.service.prescription.PrescriptionSafetyService;
import com.hpms.service.prescription.PrescriptionService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(PrescriptionController.class)
class PrescriptionControllerTest {

    private static final String ENCOUNTER = "PK-26-0089";
    private static final String URL = "/api/v1/encounters/" + ENCOUNTER + "/prescription";
    private static final String CREATE_URL = "/api/v1/encounters/" + ENCOUNTER + "/prescriptions";
    private static final String UPDATE_URL = "/api/v1/prescriptions/DT-26-0087";

    private static final String LINE = "{\"medicationId\":\"TH-0001\",\"quantity\":30,"
            + "\"dosageInstructions\":\"1 viên/lần\",\"administrationRoute\":\"Uống\","
            + "\"usageFrequency\":\"Sáng 1 viên sau ăn\",\"durationDays\":30}";
    private static final String BODY = "{\"doctorInstructions\":\"Tái khám sau 1 tháng\",\"lines\":[" + LINE + "]}";

    private static final PrescriptionResponse DRAFT = new PrescriptionResponse("DT-26-0087", "DT-26-0087", "DRAFT",
            Instant.parse("2026-10-11T02:15:00Z"), new PrescriptionResponse.Doctor("NV-26-0002", "Trần Minh Khoa"),
            "Tái khám sau 1 tháng, theo dõi huyết áp tại nhà.", null, null,
            List.of(new PrescriptionResponse.Line("CTDT-DT-26-0087-0001",
                    new PrescriptionResponse.MedicationSummary("TH-0001", "TH-0001", "Amlodipine 5mg", "Amlodipine", "5", "mg",
                            "Viên nén"),
                    30, "1 viên/lần", "Uống", "Sáng 1 viên sau ăn", 30)));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PrescriptionService prescriptionService;
    @MockitoBean private PrescriptionSafetyService safetyService;

    // ------------------------------------------------------------------
    // Opening the workspace (UC-PRES-04.1.a)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A doctor opens the prescribing screen: 200 with the draft, its lines and the medication, nothing cacheable")
    void open() throws Exception {
        when(prescriptionService.openWorkspace(any(), eq(ENCOUNTER)))
                .thenReturn(new PrescriptionWorkspaceResponse(ENCOUNTER, true, DRAFT, null));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.DOCTOR, "DEP_OUTPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.encounterId").value(ENCOUNTER))
                .andExpect(jsonPath("$.data.canPrescribe").value(true))
                .andExpect(jsonPath("$.data.effective").value((Object) null))
                .andExpect(jsonPath("$.data.draft.prescriptionId").value("DT-26-0087"))
                .andExpect(jsonPath("$.data.draft.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.draft.doctor.fullName").value("Trần Minh Khoa"))
                .andExpect(jsonPath("$.data.draft.doctorInstructions")
                        .value("Tái khám sau 1 tháng, theo dõi huyết áp tại nhà."))
                .andExpect(jsonPath("$.data.draft.lines.length()").value(1))
                .andExpect(jsonPath("$.data.draft.lines[0].detailId").value("CTDT-DT-26-0087-0001"))
                .andExpect(jsonPath("$.data.draft.lines[0].medication.medicationId").value("TH-0001"))
                .andExpect(jsonPath("$.data.draft.lines[0].medication.commercialName").value("Amlodipine 5mg"))
                .andExpect(jsonPath("$.data.draft.lines[0].medication.activeIngredient").value("Amlodipine"))
                .andExpect(jsonPath("$.data.draft.lines[0].quantity").value(30))
                .andExpect(jsonPath("$.data.draft.lines[0].dosageInstructions").value("1 viên/lần"))
                .andExpect(jsonPath("$.data.draft.lines[0].administrationRoute").value("Uống"))
                .andExpect(jsonPath("$.data.draft.lines[0].usageFrequency").value("Sáng 1 viên sau ăn"))
                .andExpect(jsonPath("$.data.draft.lines[0].durationDays").value(30));

        ArgumentCaptor<Caller> callerCaptor = ArgumentCaptor.forClass(Caller.class);
        verify(prescriptionService).openWorkspace(callerCaptor.capture(), eq(ENCOUNTER));
        assertThat(callerCaptor.getValue().userId()).isEqualTo(TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Opening when nothing was saved yet: 200, can prescribe, both prescriptions are null")
    void openEmpty() throws Exception {
        when(prescriptionService.openWorkspace(any(), eq(ENCOUNTER)))
                .thenReturn(new PrescriptionWorkspaceResponse(ENCOUNTER, true, null, null));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canPrescribe").value(true))
                .andExpect(jsonPath("$.data.draft").value((Object) null))
                .andExpect(jsonPath("$.data.effective").value((Object) null));
    }

    @Test
    @DisplayName("Opening a signed visit: 200, cannot prescribe, only the prescription in force is shown")
    void openSigned() throws Exception {
        PrescriptionResponse effective = new PrescriptionResponse("DT-26-0080", "DT-26-0080", "LOCKED",
                Instant.parse("2026-10-01T08:00:00Z"), DRAFT.doctor(), "Uống đều", null, null, DRAFT.lines());
        when(prescriptionService.openWorkspace(any(), eq(ENCOUNTER)))
                .thenReturn(new PrescriptionWorkspaceResponse(ENCOUNTER, false, null, effective));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canPrescribe").value(false))
                .andExpect(jsonPath("$.data.draft").value((Object) null))
                .andExpect(jsonPath("$.data.effective.prescriptionId").value("DT-26-0080"))
                .andExpect(jsonPath("$.data.effective.status").value("LOCKED"));
    }

    @Test
    @DisplayName("What the service refuses comes back with its code and status: visit not found, not assigned, profile missing")
    void openRefusals() throws Exception {
        when(prescriptionService.openWorkspace(any(), eq("PK-MISSING")))
                .thenThrow(new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        when(prescriptionService.openWorkspace(any(), eq("PK-OTHER")))
                .thenThrow(new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED));
        when(prescriptionService.openWorkspace(any(), eq("PK-NOPROFILE")))
                .thenThrow(new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));

        mockMvc.perform(get("/api/v1/encounters/PK-MISSING/prescription").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLI_001"));
        mockMvc.perform(get("/api/v1/encounters/PK-OTHER/prescription").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLI_004"));
        mockMvc.perform(get("/api/v1/encounters/PK-NOPROFILE/prescription").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("ENC_009"));
    }

    @Test
    @DisplayName("Only a doctor opens the prescribing screen: others get 403, without a token it is 401")
    void openOnlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());

        verifyNoInteractions(prescriptionService);
    }

    // ------------------------------------------------------------------
    // Writing: creating, saving again and cancelling (UC-PRES-04.1.e, 04.1.f)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The first save: 201 Created with the draft, nothing cacheable")
    void create() throws Exception {
        when(prescriptionService.createDraft(any(), eq(ENCOUNTER), any(), any())).thenReturn(Idempotent.fresh(DRAFT));

        mockMvc.perform(post(CREATE_URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Đã lưu đơn thuốc nháp"))
                .andExpect(jsonPath("$.data.prescriptionId").value("DT-26-0087"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        ArgumentCaptor<SavePrescriptionRequest> requestCaptor = ArgumentCaptor.forClass(SavePrescriptionRequest.class);
        verify(prescriptionService).createDraft(any(), eq(ENCOUNTER), requestCaptor.capture(), isNull());
        assertThat(requestCaptor.getValue().doctorInstructions()).isEqualTo("Tái khám sau 1 tháng");
        assertThat(requestCaptor.getValue().lines()).hasSize(1);
    }

    @Test
    @DisplayName("Saving the draft again: 200 with the draft")
    void saveAgain() throws Exception {
        when(prescriptionService.saveDraft(any(), eq("DT-26-0087"), any())).thenReturn(DRAFT);

        mockMvc.perform(put(UPDATE_URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Đã lưu đơn thuốc nháp"))
                .andExpect(jsonPath("$.data.prescriptionId").value("DT-26-0087"));

        verify(prescriptionService).saveDraft(any(), eq("DT-26-0087"), any());
    }

    @Test
    @DisplayName("A line with bad fields is a 400 validation error: quantity <= 0, text shorter than 2, duration < 1")
    void lineValidation() throws Exception {
        String badQuantity = "{\"medicationId\":\"TH-1\",\"quantity\":0,\"dosageInstructions\":\"1 viên\","
                + "\"administrationRoute\":\"Uống\",\"usageFrequency\":\"Sáng 1\",\"durationDays\":5}";
        String textTooShort = "{\"medicationId\":\"TH-1\",\"quantity\":1,\"dosageInstructions\":\"a\","
                + "\"administrationRoute\":\"Uống\",\"usageFrequency\":\"Sáng 1\",\"durationDays\":5}";
        String badDuration = "{\"medicationId\":\"TH-1\",\"quantity\":1,\"dosageInstructions\":\"1 viên\","
                + "\"administrationRoute\":\"Uống\",\"usageFrequency\":\"Sáng 1\",\"durationDays\":0}";

        for (String line : List.of(badQuantity, textTooShort, badDuration)) {
            mockMvc.perform(post(CREATE_URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"lines\":[" + line + "]}"))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(prescriptionService);
    }

    @Test
    @DisplayName("More than 50 lines is refused with a 400 validation error")
    void tooManyLines() throws Exception {
        String fiftyOne = String.join(",", Collections.nCopies(51, LINE));

        mockMvc.perform(post(CREATE_URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\":[" + fiftyOne + "]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(prescriptionService);
    }

    @Test
    @DisplayName("Cancelling: 200 with the prescription as cancelled")
    void cancel() throws Exception {
        when(prescriptionService.cancel(any(), eq("DT-26-0087"))).thenReturn(Idempotent.fresh(new PrescriptionResponse(
                "DT-26-0087", "DT-26-0087", "CANCELLED", DRAFT.prescribedAt(), DRAFT.doctor(), null, null, null,
                DRAFT.lines())));

        mockMvc.perform(post(UPDATE_URL + "/cancel").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Đã hủy đơn thuốc nháp"))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
    }

    @Test
    @DisplayName("What the service refuses comes back with its code and status: no line, locked, already there, unavailable")
    void writeRefusals() throws Exception {
        when(prescriptionService.createDraft(any(), eq("PK-1"), any(), any()))
                .thenThrow(new AppException(PrescriptionErrorCode.EMPTY_PRESCRIPTION));
        when(prescriptionService.createDraft(any(), eq("PK-2"), any(), any()))
                .thenThrow(new AppException(PrescriptionErrorCode.ENCOUNTER_ALREADY_HAS_PRESCRIPTION));
        when(prescriptionService.createDraft(any(), eq("PK-3"), any(), any()))
                .thenThrow(new AppException(PrescriptionErrorCode.MEDICATION_UNAVAILABLE));
        when(prescriptionService.saveDraft(any(), eq("DT-LOCKED"), any()))
                .thenThrow(new AppException(PrescriptionErrorCode.PRESCRIPTION_LOCKED));
        when(prescriptionService.saveDraft(any(), eq("DT-GONE"), any()))
                .thenThrow(new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));
        when(prescriptionService.cancel(any(), eq("DT-LOCKED")))
                .thenThrow(new AppException(PrescriptionErrorCode.PRESCRIPTION_LOCKED));
        when(prescriptionService.cancel(any(), eq("DT-DONE")))
                .thenThrow(new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_DRAFT));

        postCreate("PK-1").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("RX_009"));
        postCreate("PK-2").andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("RX_006"));
        postCreate("PK-3").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("RX_010"));
        mockMvc.perform(put("/api/v1/prescriptions/DT-LOCKED").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("RX_007"));
        mockMvc.perform(put("/api/v1/prescriptions/DT-GONE").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RX_001"));
        mockMvc.perform(post("/api/v1/prescriptions/DT-LOCKED/cancel").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("RX_007"));
        mockMvc.perform(post("/api/v1/prescriptions/DT-DONE/cancel").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("RX_008"));
    }

    private ResultActions postCreate(String encounterId) throws Exception {
        return mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/prescriptions")
                .with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON).content(BODY));
    }

    @Test
    @DisplayName("Only a doctor writes a prescription: others get 403, without a token it is 401, nothing reaches the service")
    void writeOnlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(post(CREATE_URL).with(TestTokens.access(role)).contentType(MediaType.APPLICATION_JSON)
                    .content(BODY)).andExpect(status().isForbidden());
            mockMvc.perform(put(UPDATE_URL).with(TestTokens.access(role)).contentType(MediaType.APPLICATION_JSON)
                    .content(BODY)).andExpect(status().isForbidden());
            mockMvc.perform(post(UPDATE_URL + "/cancel").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post(CREATE_URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(prescriptionService);
    }

    // ------------------------------------------------------------------
    // Medication Safety Check (UC-PRES-04.3, 04.4, 04.5)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Evaluating safety: 200 OK with safety check response, ALLOW decision")
    void evaluateSafetyAllow() throws Exception {
        SafetyCheckResponse response = new SafetyCheckResponse(
                "KQAT-26-0001",
                "DT-26-0087",
                Instant.parse("2026-10-11T02:16:00Z"),
                "ALLOW",
                true,
                false,
                null,
                "PASSED",
                null,
                "PASSED",
                null,
                "internal / cache",
                List.of(),
                List.of(),
                List.of()
        );
        when(safetyService.evaluate(any(), eq("DT-26-0087"), any())).thenReturn(response);

        mockMvc.perform(post(UPDATE_URL + "/safety-check")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Kết quả kiểm tra an toàn đơn thuốc"))
                .andExpect(jsonPath("$.data.checkId").value("KQAT-26-0001"))
                .andExpect(jsonPath("$.data.systemDecision").value("ALLOW"))
                .andExpect(jsonPath("$.data.canProceed").value(true));
    }

    @Test
    @DisplayName("Evaluating safety: 200 OK with WARNING and clinical justification allows proceeding")
    void evaluateSafetyWarningWithJustification() throws Exception {
        SafetyCheckResponse response = new SafetyCheckResponse(
                "KQAT-26-0002",
                "DT-26-0087",
                Instant.parse("2026-10-11T02:17:00Z"),
                "WARNING",
                true,
                false,
                "Bệnh nhân dùng quen liều, theo dõi chỉ số INR hàng tuần.",
                "PASSED",
                null,
                "CONFLICT",
                "MODERATE",
                "rxcheck / external",
                List.of(new SafetyCheckResponse.SafetyWarningItem(
                        "INTERACTION", "MODERATE", "Tương tác vừa", "Cần theo dõi INR")),
                List.of(),
                List.of(new SafetyCheckResponse.DdiConflictItem(
                        "Warfarin", "Aspirin", "MODERATE", "Cần theo dõi INR", "rxcheck / external"))
        );
        when(safetyService.evaluate(any(), eq("DT-26-0087"), any())).thenReturn(response);

        mockMvc.perform(post(UPDATE_URL + "/safety-check")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clinicalJustification\":\"Bệnh nhân dùng quen liều, theo dõi chỉ số INR hàng tuần.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemDecision").value("WARNING"))
                .andExpect(jsonPath("$.data.canProceed").value(true))
                .andExpect(jsonPath("$.data.warnings.length()").value(1));
    }

    @Test
    @DisplayName("Reading latest safety check: 200 OK when exists, 404 when missing")
    void getLatestSafetyCheck() throws Exception {
        SafetyCheckResponse response = new SafetyCheckResponse(
                "KQAT-26-0001", "DT-26-0087", Instant.now(), "ALLOW", true, false, null,
                "PASSED", null, "PASSED", null, "internal / cache", List.of(), List.of(), List.of()
        );
        when(safetyService.getLatest(any(), eq("DT-26-0087"))).thenReturn(response);
        when(safetyService.getLatest(any(), eq("DT-NONE")))
                .thenThrow(new AppException(PrescriptionErrorCode.SAFETY_CHECK_NOT_FOUND));

        mockMvc.perform(get(UPDATE_URL + "/safety-check").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkId").value("KQAT-26-0001"))
                .andExpect(jsonPath("$.data.stale").value(false));

        mockMvc.perform(get("/api/v1/prescriptions/DT-NONE/safety-check").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RX_012"));
    }

    @Test
    @DisplayName("Locking a prescription: 200 OK with LOCKED status")
    void lockPrescription() throws Exception {
        PrescriptionResponse locked = new PrescriptionResponse(
                "DT-26-0087", "DT-26-0087", "LOCKED", Instant.now(),
                new PrescriptionResponse.Doctor("NV-26-0002", "BS. Trần"),
                "Uống đều đặn", null, null, List.of()
        );
        when(prescriptionService.lock(any(), eq("DT-26-0087"), any())).thenReturn(Idempotent.fresh(locked));

        mockMvc.perform(post(UPDATE_URL + "/lock")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clinicalJustification\":\"Bệnh nhân tuân thủ điều trị tốt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.data.prescriptionId").value("DT-26-0087"))
                .andExpect(jsonPath("$.data.status").value("LOCKED"));
    }

    @Test
    @DisplayName("Replacing a locked prescription: 201 Created with DRAFT replacement linking parent")
    void replacePrescription() throws Exception {
        PrescriptionResponse replacement = new PrescriptionResponse(
                "DT-26-0088", "DT-26-0088", "DRAFT", Instant.now(),
                new PrescriptionResponse.Doctor("NV-26-0002", "BS. Trần"),
                "Uống đều đặn", "DT-26-0087", "Đổi sang thuốc thế hệ mới", List.of()
        );
        when(prescriptionService.replace(any(), eq("DT-26-0087"), any(), any()))
                .thenReturn(Idempotent.fresh(replacement));

        mockMvc.perform(post(UPDATE_URL + "/replace")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replacementReason\":\"Đổi sang thuốc thế hệ mới\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.data.prescriptionId").value("DT-26-0088"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.replacesPrescriptionId").value("DT-26-0087"));
    }

    @Test
    @DisplayName("Idempotency-Key is passed to the service on the first save and on a replacement")
    void idempotencyKeyReachesTheService() throws Exception {
        when(prescriptionService.createDraft(any(), eq(ENCOUNTER), any(), any())).thenReturn(Idempotent.fresh(DRAFT));
        when(prescriptionService.replace(any(), eq("DT-26-0087"), any(), any())).thenReturn(Idempotent.fresh(DRAFT));

        mockMvc.perform(post(CREATE_URL).with(TestTokens.access(Role.DOCTOR))
                        .header("Idempotency-Key", "0f8b2c4e-9a1d-4c7e")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        mockMvc.perform(post(UPDATE_URL + "/replace").with(TestTokens.access(Role.DOCTOR))
                        .header("Idempotency-Key", "7c1e5a90-3b2f-4d11")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replacementReason\":\"Đổi sang thuốc thế hệ mới\"}"))
                .andExpect(status().isCreated());

        verify(prescriptionService).createDraft(any(), eq(ENCOUNTER), any(), eq("0f8b2c4e-9a1d-4c7e"));
        verify(prescriptionService).replace(any(), eq("DT-26-0087"), any(), eq("7c1e5a90-3b2f-4d11"));
    }

    @Test
    @DisplayName("A replayed request answers 200 with Idempotent-Replayed: true on all four operations, never cached")
    void replayedRequestsAnswerOk() throws Exception {
        when(prescriptionService.createDraft(any(), eq(ENCOUNTER), any(), any())).thenReturn(Idempotent.replay(DRAFT));
        when(prescriptionService.replace(any(), eq("DT-26-0087"), any(), any())).thenReturn(Idempotent.replay(DRAFT));
        when(prescriptionService.cancel(any(), eq("DT-26-0087"))).thenReturn(Idempotent.replay(DRAFT));
        when(prescriptionService.lock(any(), eq("DT-26-0087"), any())).thenReturn(Idempotent.replay(DRAFT));

        List<MockHttpServletRequestBuilder> retries = List.of(
                post(CREATE_URL).contentType(MediaType.APPLICATION_JSON).content(BODY),
                post(UPDATE_URL + "/replace").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replacementReason\":\"Đổi sang thuốc thế hệ mới\"}"),
                post(UPDATE_URL + "/cancel"),
                post(UPDATE_URL + "/lock"));
        for (MockHttpServletRequestBuilder retry : retries) {
            mockMvc.perform(retry.with(TestTokens.access(Role.DOCTOR)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Idempotent-Replayed", "true"))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.status").value(200))
                    .andExpect(jsonPath("$.data.prescriptionId").value(DRAFT.prescriptionId()));
        }
    }

    @Test
    @DisplayName("A key reused for another request is answered 422 RX_017")
    void reusedKeyIsUnprocessable() throws Exception {
        when(prescriptionService.createDraft(any(), eq(ENCOUNTER), any(), any()))
                .thenThrow(new AppException(PrescriptionErrorCode.IDEMPOTENCY_KEY_REUSED));

        mockMvc.perform(post(CREATE_URL).with(TestTokens.access(Role.DOCTOR))
                        .header("Idempotency-Key", "0f8b2c4e-9a1d-4c7e")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("RX_017"));
    }

    @Test
    @DisplayName("Replacing a prescription with reason too short (< 5 chars): 400 Bad Request")
    void replacePrescriptionReasonTooShort() throws Exception {
        mockMvc.perform(post(UPDATE_URL + "/replace")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replacementReason\":\"Đổi\"}"))
                .andExpect(status().isBadRequest());
    }
}
