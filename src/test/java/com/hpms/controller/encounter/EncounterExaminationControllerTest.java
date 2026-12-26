package com.hpms.controller.encounter;

import com.hpms.dto.request.encounter.SaveExaminationRequest;
import com.hpms.dto.response.encounter.ExaminationResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterExaminationService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(EncounterExaminationController.class)
class EncounterExaminationControllerTest {

    private static final String ENCOUNTER = "PK-26-0128";
    private static final String URL = "/api/v1/encounters/" + ENCOUNTER + "/examination";

    private static final ExaminationResponse DRAFT = new ExaminationResponse(ENCOUNTER, "IN_PROGRESS", true,
            new ExaminationResponse.Patient("BN-26-0001", "Nguyễn Văn An", 41, "MALE",
                    "079xxxxxx123", "090xxxx567", "DN4791234567890", "Nguyễn Thị Bình", "091xxxx999"),
            3, "DEP_OUTPATIENT", Instant.parse("2026-11-27T02:15:42Z"), "Sốt cao liên tục 3 ngày",
            "Sốt cao, ho nhiều có đờm",
            new ExaminationResponse.Diagnosis("J06", "Nhiễm trùng đường hô hấp trên cấp"), null, null);

    private static final ExaminationResponse SAVED = new ExaminationResponse(ENCOUNTER, "IN_PROGRESS", true,
            DRAFT.patient(), 3, "DEP_OUTPATIENT", DRAFT.startedAt(), "Sốt cao liên tục 3 ngày",
            "Sốt cao, ho nhiều có đờm", DRAFT.preliminaryDiagnosis(),
            new ExaminationResponse.Diagnosis("J18", "Viêm phổi, tác nhân không xác định"),
            Instant.parse("2026-11-27T03:20:00Z"));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private EncounterExaminationService examinationService;

    @Test
    @DisplayName("A doctor reads the examination: 200 with the patient, the draft and the editable flag, nothing cacheable")
    void read() throws Exception {
        when(examinationService.read(any(), eq(ENCOUNTER))).thenReturn(DRAFT);

        mockMvc.perform(get(URL).with(TestTokens.access(Role.DOCTOR, "DEP_OUTPATIENT")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.encounterId").value(ENCOUNTER))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.editable").value(true))
                .andExpect(jsonPath("$.data.patient.patientId").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.patient.fullName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.data.patient.age").value(41))
                .andExpect(jsonPath("$.data.patient.gender").value("MALE"))
                .andExpect(jsonPath("$.data.patient.citizenIdMasked").value("079xxxxxx123"))
                .andExpect(jsonPath("$.data.patient.phoneNumberMasked").value("090xxxx567"))
                .andExpect(jsonPath("$.data.patient.healthInsuranceNumber").value("DN4791234567890"))
                .andExpect(jsonPath("$.data.patient.emergencyContactName").value("Nguyễn Thị Bình"))
                .andExpect(jsonPath("$.data.patient.emergencyContactPhoneMasked").value("091xxxx999"))
                .andExpect(jsonPath("$.data.queueNumber").value(3))
                .andExpect(jsonPath("$.data.departmentCode").value("DEP_OUTPATIENT"))
                .andExpect(jsonPath("$.data.startedAt").value("2026-11-27T02:15:42Z"))
                .andExpect(jsonPath("$.data.chiefComplaint").value("Sốt cao liên tục 3 ngày"))
                .andExpect(jsonPath("$.data.clinicalSymptoms").value("Sốt cao, ho nhiều có đờm"))
                .andExpect(jsonPath("$.data.preliminaryDiagnosis.icd10Code").value("J06"))
                .andExpect(jsonPath("$.data.preliminaryDiagnosis.diseaseName").value("Nhiễm trùng đường hô hấp trên cấp"))
                // nothing saved yet is null, never missing; savedAt is only in the answer to a save
                .andExpect(jsonPath("$.data.finalDiagnosis").value((Object) null))
                .andExpect(jsonPath("$.data.savedAt").doesNotExist());

        ArgumentCaptor<Caller> caller = ArgumentCaptor.forClass(Caller.class);
        verify(examinationService).read(caller.capture(), eq(ENCOUNTER));
        assertThat(caller.getValue().userId()).isEqualTo(TestTokens.USER_ID);
    }

    @Test
    @DisplayName("A save passes the four fields on and answers with the examination as saved and when it was saved")
    void save() throws Exception {
        when(examinationService.save(any(), eq(ENCOUNTER), any())).thenReturn(SAVED);

        mockMvc.perform(patch(URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chiefComplaint\":\"Sốt cao liên tục 3 ngày\","
                                + "\"clinicalSymptoms\":\"Sốt cao, ho nhiều có đờm\","
                                + "\"preliminaryIcd10Code\":\"J06\",\"finalIcd10Code\":\"J18\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.message").value("Đã lưu thông tin khám"))
                .andExpect(jsonPath("$.data.finalDiagnosis.icd10Code").value("J18"))
                .andExpect(jsonPath("$.data.finalDiagnosis.diseaseName").value("Viêm phổi, tác nhân không xác định"))
                .andExpect(jsonPath("$.data.savedAt").value("2026-11-27T03:20:00Z"));

        ArgumentCaptor<SaveExaminationRequest> sent = ArgumentCaptor.forClass(SaveExaminationRequest.class);
        verify(examinationService).save(any(), eq(ENCOUNTER), sent.capture());
        assertThat(sent.getValue().chiefComplaint()).isEqualTo("Sốt cao liên tục 3 ngày");
        assertThat(sent.getValue().clinicalSymptoms()).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(sent.getValue().preliminaryIcd10Code()).isEqualTo("J06");
        assertThat(sent.getValue().finalIcd10Code()).isEqualTo("J18");
    }

    @Test
    @DisplayName("A field that is not sent reaches the service as null, which means it is left as it is")
    void saveWithOneField() throws Exception {
        when(examinationService.save(any(), eq(ENCOUNTER), any())).thenReturn(SAVED);

        mockMvc.perform(patch(URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clinicalSymptoms\":\"Sốt cao, ho nhiều có đờm\"}"))
                .andExpect(status().isOk());

        ArgumentCaptor<SaveExaminationRequest> sent = ArgumentCaptor.forClass(SaveExaminationRequest.class);
        verify(examinationService).save(any(), eq(ENCOUNTER), sent.capture());
        assertThat(sent.getValue().chiefComplaint()).isNull();
        assertThat(sent.getValue().preliminaryIcd10Code()).isNull();
        assertThat(sent.getValue().finalIcd10Code()).isNull();
    }

    @Test
    @DisplayName("An oversized request is a 400 and never reaches the service")
    void oversizedRequest() throws Exception {
        mockMvc.perform(patch(URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"finalIcd10Code\":\"" + "J".repeat(21) + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(examinationService);
    }

    @Test
    @DisplayName("What the service refuses comes back with its error code and HTTP status")
    void refusals() throws Exception {
        when(examinationService.save(any(), eq("PK-26-0001"), any()))
                .thenThrow(new AppException(ClinicalErrorCode.INVALID_ICD10_CODE));
        when(examinationService.save(any(), eq("PK-26-0002"), any()))
                .thenThrow(new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED));
        when(examinationService.save(any(), eq("PK-26-0003"), any()))
                .thenThrow(new AppException(ClinicalErrorCode.ENCOUNTER_ALREADY_FINALIZED));
        when(examinationService.save(any(), eq("PK-26-0004"), any()))
                .thenThrow(new AppException(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS));
        when(examinationService.save(any(), eq("PK-26-0005"), any()))
                .thenThrow(new AppException(SystemErrorCode.INVALID_PARAMETER, "Triệu chứng lâm sàng phải từ 5 đến 2000 ký tự"));
        when(examinationService.save(any(), eq("PK-26-0006"), any()))
                .thenThrow(new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
        when(examinationService.read(any(), eq("PK-26-0007")))
                .thenThrow(new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));

        String body = "{\"clinicalSymptoms\":\"Sốt cao, ho nhiều\"}";
        save("PK-26-0001", body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("CLI_003"))
                .andExpect(jsonPath("$.message").value("Chẩn đoán phải được chọn từ danh mục ICD-10 chuẩn"));
        save("PK-26-0002", body).andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLI_004"));
        save("PK-26-0003", body).andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("CLI_002"));
        save("PK-26-0004", body).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("CLI_006"));
        save("PK-26-0005", body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_006"));
        save("PK-26-0006", body).andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("ENC_009"));
        mockMvc.perform(get("/api/v1/encounters/PK-26-0007/examination").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("CLI_001"));
    }

    private org.springframework.test.web.servlet.ResultActions save(String encounterId, String body) throws Exception {
        return mockMvc.perform(patch("/api/v1/encounters/" + encounterId + "/examination")
                .with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("Only a doctor reads or saves an examination: others get 403, without a token it is 401, and the service is not reached")
    void onlyForDoctors() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(patch(URL).with(TestTokens.access(role)).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"clinicalSymptoms\":\"Sốt cao, ho nhiều\"}"))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(patch(URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(examinationService);
    }
}
