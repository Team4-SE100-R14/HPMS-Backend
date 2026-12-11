package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.controller.IdempotentResponses;
import com.hpms.dto.request.inpatient.AdmitPatientRequest;
import com.hpms.dto.response.inpatient.AdmissionResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.service.inpatient.InpatientAdmissionService;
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

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(InpatientAdmissionController.class)
class InpatientAdmissionControllerTest {

    private static final String ENCOUNTER_ID = "PK-26-0089";
    private static final String URL = "/api/v1/encounters/" + ENCOUNTER_ID + "/admission";
    private static final String KEY = "0f8b2c4e-9a1d-4c7e";
    private static final String BODY = """
            {"treatmentDepartmentCode":"DEP_INPATIENT","attendingDoctorId":"NV-26-0005",
             "admissionDiagnosis":"Viêm phổi cộng đồng mức độ vừa","icd10Code":"J18"}""";

    private static final AdmissionResponse ADMISSION = new AdmissionResponse(
            "BA-26-0059", "INITIALIZED", "BN-26-0901", "DEP_INPATIENT",
            new AdmissionResponse.DoctorSummary("NV-26-0005", "BS. Lê Thu Hà"),
            "Viêm phổi cộng đồng mức độ vừa",
            new AdmissionResponse.DiagnosisSummary("J18", "Viêm phổi, không xác định"),
            Instant.parse("2026-12-05T03:20:00Z"),
            new AdmissionResponse.SourceEncounterSummary(ENCOUNTER_ID, "COMPLETED",
                    Instant.parse("2026-12-05T03:20:00Z")));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private InpatientAdmissionService admissionService;

    private ResultActions admit(String body, String key) throws Exception {
        var request = post(URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mockMvc.perform(request);
    }

    // ------------------------------------------------------------------
    // Answers
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A new admission answers 201 with the record waiting for a bed and is never cached")
    void admissionIsCreated() throws Exception {
        when(admissionService.admit(eq(ENCOUNTER_ID), any(), eq(KEY), any())).thenReturn(Idempotent.fresh(ADMISSION));

        admit(BODY, KEY)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist(IdempotentResponses.HEADER_REPLAYED))
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.message").value("Đã chỉ định nhập viện, bệnh nhân chờ xếp giường"))
                .andExpect(jsonPath("$.data.inpatientId").value("BA-26-0059"))
                .andExpect(jsonPath("$.data.status").value("INITIALIZED"))
                .andExpect(jsonPath("$.data.treatmentDepartmentCode").value("DEP_INPATIENT"))
                .andExpect(jsonPath("$.data.attendingDoctor.staffId").value("NV-26-0005"))
                .andExpect(jsonPath("$.data.icd10.icd10Code").value("J18"))
                .andExpect(jsonPath("$.data.sourceEncounter.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("The request and the key are handed to the service, with the account of the caller")
    void requestReachesTheService() throws Exception {
        when(admissionService.admit(any(), any(), any(), any())).thenReturn(Idempotent.fresh(ADMISSION));

        admit("""
                {"treatmentDepartmentCode":"  DEP_INPATIENT ","attendingDoctorId":"NV-26-0005",
                 "admissionDiagnosis":"  Viêm phổi cộng đồng  ","icd10Code":"J18"}""", KEY)
                .andExpect(status().isCreated());

        ArgumentCaptor<AdmitPatientRequest> request = ArgumentCaptor.forClass(AdmitPatientRequest.class);
        verify(admissionService).admit(eq(ENCOUNTER_ID), request.capture(), eq(KEY), eq(TestTokens.USER_ID));
        assertThat(request.getValue().treatmentDepartmentCode()).isEqualTo("DEP_INPATIENT");
        assertThat(request.getValue().admissionDiagnosis()).isEqualTo("Viêm phổi cộng đồng");
    }

    @Test
    @DisplayName("A request sent again answers 200 with Idempotent-Replayed: true, never cached")
    void retriedAdmissionIsReplayed() throws Exception {
        when(admissionService.admit(eq(ENCOUNTER_ID), any(), eq(KEY), any())).thenReturn(Idempotent.replay(ADMISSION));

        admit(BODY, KEY)
                .andExpect(status().isOk())
                .andExpect(header().string(IdempotentResponses.HEADER_REPLAYED, "true"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("Chỉ định nhập viện đã được ghi nhận trước đó"))
                .andExpect(jsonPath("$.data.inpatientId").value("BA-26-0059"));
    }

    @Test
    @DisplayName("Without the Idempotency-Key header the service gets no key and answers CLI_011")
    void missingKeyIsLeftToTheService() throws Exception {
        when(admissionService.admit(eq(ENCOUNTER_ID), any(), isNull(), any()))
                .thenThrow(new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID));

        admit(BODY, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("CLI_011"));
    }

    @Test
    @DisplayName("Refusals of the service are answered with their status and code, in Vietnamese")
    void refusalsKeepTheirStatusAndCode() throws Exception {
        when(admissionService.admit(eq(ENCOUNTER_ID), any(), any(), any()))
                .thenThrow(new AppException(InpatientErrorCode.ACTIVE_ADMISSION_EXISTS))
                .thenThrow(new AppException(InpatientErrorCode.TREATMENT_DEPARTMENT_INVALID))
                .thenThrow(new AppException(InpatientErrorCode.ADMISSION_KEY_REUSED))
                .thenThrow(new AppException(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS))
                .thenThrow(new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED));

        admit(BODY, KEY).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("INP_001"))
                .andExpect(jsonPath("$.message").value(InpatientErrorCode.ACTIVE_ADMISSION_EXISTS.message()));
        admit(BODY, KEY).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_002"));
        admit(BODY, KEY).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("INP_004"));
        admit(BODY, KEY).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLI_006"));
        admit(BODY, KEY).andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLI_004"));
    }

    // ------------------------------------------------------------------
    // Validation: a rejected request never reaches the service
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A field that is missing, empty or out of bounds is a 400 and the service is not called")
    void invalidFieldsAreRefused() throws Exception {
        String[] invalidBodies = {
                "{}",
                bodyWith("", "NV-26-0005", "Viêm phổi cộng đồng", "J18"),
                bodyWith("DEP_INPATIENT", "   ", "Viêm phổi cộng đồng", "J18"),
                bodyWith("DEP_INPATIENT", "NV-26-0005", "abcd", "J18"),
                bodyWith("DEP_INPATIENT", "NV-26-0005", "x".repeat(501), "J18"),
                bodyWith("DEP_INPATIENT", "NV-26-0005", "Viêm phổi cộng đồng", ""),
                bodyWith("DEP_INPATIENT", "NV-26-0005", "Viêm phổi cộng đồng", "J".repeat(21)),
        };
        for (String invalid : invalidBodies) {
            admit(invalid, KEY).andExpect(status().isBadRequest());
        }

        verifyNoInteractions(admissionService);
    }

    @Test
    @DisplayName("A body that is not JSON is a 400 and the service is not called")
    void malformedBody() throws Exception {
        admit("not json", KEY).andExpect(status().isBadRequest());

        verifyNoInteractions(admissionService);
    }

    // ------------------------------------------------------------------
    // Who may call
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Without a token the answer is 401")
    void noToken() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY).header("Idempotency-Key", KEY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(admissionService);
    }

    @Test
    @DisplayName("Only a doctor may admit: every other role is refused with 403 and the service is not called")
    void onlyDoctorsMayAdmit() throws Exception {
        for (Role role : new Role[]{Role.NURSE, Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.ADMIN,
                Role.PATIENT}) {
            mockMvc.perform(post(URL).with(TestTokens.access(role)).contentType(MediaType.APPLICATION_JSON)
                            .content(BODY).header("Idempotency-Key", KEY))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(admissionService);
    }

    @Test
    @DisplayName("A token that is only good for the second login step cannot admit")
    void mfaPendingTokenIsRefused() throws Exception {
        mockMvc.perform(post(URL).with(TestTokens.mfaPending()).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).header("Idempotency-Key", KEY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(admissionService);
    }

    private static String bodyWith(String department, String doctor, String diagnosis, String icd10Code) {
        return "{\"treatmentDepartmentCode\":\"" + department + "\",\"attendingDoctorId\":\"" + doctor
                + "\",\"admissionDiagnosis\":\"" + diagnosis + "\",\"icd10Code\":\"" + icd10Code + "\"}";
    }
}
