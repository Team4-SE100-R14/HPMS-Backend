package com.hpms.controller.patient;

import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.patient.DiagnosisResponse;
import com.hpms.dto.response.patient.OwnUnmaskResponse;
import com.hpms.dto.response.patient.PatientEncounterDetailResponse;
import com.hpms.dto.response.patient.PatientEncounterSummaryResponse;
import com.hpms.dto.response.patient.PatientInpatientSummaryResponse;
import com.hpms.dto.response.patient.PatientMedicationResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultDetailResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultSummaryResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.enums.PiiField;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.service.patient.PatientEncounterPortalService;
import com.hpms.service.patient.PatientInpatientPortalService;
import com.hpms.service.patient.PatientMedicationPortalService;
import com.hpms.service.patient.PatientParaclinicalPortalService;
import com.hpms.service.patient.PatientPortalService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(PatientPortalController.class)
class PatientPortalControllerTest {

    private static final String URL = "/api/v1/patient/profile";
    private static final PatientProfileResponse PROFILE = new PatientProfileResponse("BN-26-0001", "HSSK-26-0001",
            "Nguyễn Văn An", LocalDate.of(1985, 8, 15), "MALE", "12 Nguyễn Trãi, Quận 1", "079xxxxxx123",
            "090xxxx567", new PatientProfileResponse.EmergencyContact("Nguyễn Thị Lan (Vợ)", "091xxxx789"),
            "DN4797912345678", LocalDate.of(2026, 11, 12),
            List.of(new PatientProfileResponse.Allergy("Penicillin", "ANAPHYLAXIS", "Sốc phản vệ",
                    LocalDate.of(2024, 3, 2))),
            List.of(new PatientProfileResponse.MedicalHistoryItem("I10", "Bệnh tăng huyết áp vô căn (nguyên phát)",
                    LocalDate.of(2025, 9, 28), "ONGOING", true)));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientPortalService portalService;
    @MockitoBean private PatientEncounterPortalService encounterService;
    @MockitoBean private PatientInpatientPortalService inpatientService;
    @MockitoBean private PatientMedicationPortalService medicationService;
    @MockitoBean private PatientParaclinicalPortalService paraclinicalService;

    @Test
    @DisplayName("A patient reads their profile: 200, masked identifiers, allergies, and nothing cacheable")
    void profile() throws Exception {
        when(portalService.profile(any(), any())).thenReturn(PROFILE);

        mockMvc.perform(get(URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.patientCode").value("BN-26-0001"))
                .andExpect(jsonPath("$.data.healthRecordId").value("HSSK-26-0001"))
                .andExpect(jsonPath("$.data.citizenIdMasked").value("079xxxxxx123"))
                .andExpect(jsonPath("$.data.phoneNumberMasked").value("090xxxx567"))
                .andExpect(jsonPath("$.data.emergencyContact.phoneMasked").value("091xxxx789"))
                .andExpect(jsonPath("$.data.healthInsuranceNumber").value("DN4797912345678"))
                .andExpect(jsonPath("$.data.allergies[0].activeIngredient").value("Penicillin"))
                .andExpect(jsonPath("$.data.allergies[0].manifestation").value("Sốc phản vệ"))
                .andExpect(jsonPath("$.data.medicalHistory[0].icd10Code").value("I10"))
                .andExpect(jsonPath("$.data.medicalHistory[0].conditionName")
                        .value("Bệnh tăng huyết áp vô căn (nguyên phát)"))
                .andExpect(jsonPath("$.data.medicalHistory[0].diagnosisDate").value("2025-09-28"))
                .andExpect(jsonPath("$.data.medicalHistory[0].status").value("ONGOING"))
                .andExpect(jsonPath("$.data.medicalHistory[0].chronicDisease").value(true))
                .andExpect(jsonPath("$.data.citizenId").doesNotExist());

        verify(portalService).profile(TestTokens.USER_ID, null);
    }

    @Test
    @DisplayName("The patient asked for is handed to the service, which refuses anyone but the account's own")
    void askingForAPatient() throws Exception {
        when(portalService.profile(any(), eq("BN-26-0002")))
                .thenThrow(new AppException(PatientErrorCode.HEALTH_RECORD_ACCESS_FORBIDDEN));

        mockMvc.perform(get(URL).param("patientId", "BN-26-0002").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_013"))
                .andExpect(jsonPath("$.message")
                        .value("Bạn không có quyền xem hồ sơ sức khỏe ngoài tài khoản đã đăng ký."));
    }

    @Test
    @DisplayName("An account that belongs to no patient is 404 with PAT_014")
    void accountNotLinked() throws Exception {
        when(portalService.profile(any(), any()))
                .thenThrow(new AppException(PatientErrorCode.PATIENT_ACCOUNT_NOT_LINKED));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_014"));
    }

    @Test
    @DisplayName("Only a patient may use the portal: staff and admins get 403 and the service is not reached")
    void onlyPatients() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(portalService, encounterService, inpatientService, medicationService,
                paraclinicalService);
    }

    @Test
    @DisplayName("Without a token the portal is 401")
    void needsAToken() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(portalService);
    }

    // ---------------- showing the hidden values ----------------

    private static final String UNMASK_URL = "/api/v1/patient/profile/unmask";
    private static final String UNMASK_BODY = "{\"attributes\":[\"CITIZEN_ID\",\"PHONE_NUMBER\"]}";

    @Test
    @DisplayName("A patient reveals the citizen ID and the phone number: 200, the values by attribute, nothing cacheable")
    void unmask() throws Exception {
        Map<PiiField, String> values = new LinkedHashMap<>();
        values.put(PiiField.CITIZEN_ID, "079085012345");
        values.put(PiiField.PHONE_NUMBER, "0902123567");
        when(portalService.unmask(any(), any(), any())).thenReturn(new OwnUnmaskResponse(values));

        mockMvc.perform(post(UNMASK_URL).with(TestTokens.access(Role.PATIENT))
                        .contentType(MediaType.APPLICATION_JSON).content(UNMASK_BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.values.CITIZEN_ID").value("079085012345"))
                .andExpect(jsonPath("$.data.values.PHONE_NUMBER").value("0902123567"))
                .andExpect(jsonPath("$.data.displaySeconds").doesNotExist());

        verify(portalService).unmask(TestTokens.USER_ID, null, List.of(PiiField.CITIZEN_ID, PiiField.PHONE_NUMBER));
    }

    @Test
    @DisplayName("Another patient asked for in the query is handed to the service, which refuses it with PAT_013")
    void unmaskAnotherPatient() throws Exception {
        when(portalService.unmask(any(), eq("BN-26-0002"), any()))
                .thenThrow(new AppException(PatientErrorCode.HEALTH_RECORD_ACCESS_FORBIDDEN));

        mockMvc.perform(post(UNMASK_URL).param("patientId", "BN-26-0002").with(TestTokens.access(Role.PATIENT))
                        .contentType(MediaType.APPLICATION_JSON).content(UNMASK_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_013"));
    }

    @Test
    @DisplayName("A missing, empty or unknown attribute list, or more than three, is a validation error and never reaches the service")
    void unmaskValidation() throws Exception {
        for (String body : new String[]{"{}", "{\"attributes\":[]}", "{\"attributes\":[\"PASSWORD\"]}",
                "{\"attributes\":[null]}",
                "{\"attributes\":[\"CITIZEN_ID\",\"PHONE_NUMBER\",\"EMERGENCY_CONTACT_PHONE\",\"CITIZEN_ID\"]}"}) {
            mockMvc.perform(post(UNMASK_URL).with(TestTokens.access(Role.PATIENT))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(portalService);
    }

    @Test
    @DisplayName("Only a patient may reveal their values: staff get 403, and without a token it is 401")
    void unmaskOnlyForPatients() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE, Role.ADMIN)) {
            mockMvc.perform(post(UNMASK_URL).with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content(UNMASK_BODY))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post(UNMASK_URL).contentType(MediaType.APPLICATION_JSON).content(UNMASK_BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(portalService);
    }

    // ---------------- completed outpatient visits ----------------

    private static final String ENCOUNTERS_URL = "/api/v1/patient/encounters";
    private static final PatientEncounterSummaryResponse SUMMARY = new PatientEncounterSummaryResponse("PK-26-0128",
            LocalDate.of(2026, 9, 28), "COMPLETED", "Phan Huỳnh Hùng", "Khoa Tim mạch",
            new DiagnosisResponse("I10", "Bệnh tăng huyết áp vô căn (nguyên phát)"));
    private static final PatientEncounterDetailResponse DETAIL = new PatientEncounterDetailResponse("PK-26-0128",
            LocalDate.of(2026, 9, 28), Instant.parse("2026-09-28T03:00:00Z"), "COMPLETED",
            new PatientEncounterDetailResponse.Doctor("Phan Huỳnh Hùng", "Khoa Tim mạch"),
            new DiagnosisResponse("I10", "Bệnh tăng huyết áp vô căn (nguyên phát)"),
            "Bệnh nhân tuân thủ phác đồ thuốc, tái khám sau 30 ngày.", "Hạn chế ăn mặn.",
            List.of(new PatientEncounterDetailResponse.Prescription("DT-26-0001", Instant.parse("2026-09-28T02:30:00Z"),
                    List.of(new PatientEncounterDetailResponse.Medicine("Amlodipine", "Amlodipine", "5mg", 30, "Viên",
                            "1 viên/ngày", "Uống vào buổi sáng sau ăn", "ORAL", 30)))),
            List.of(new PatientEncounterDetailResponse.ParaclinicalResult("CTCLS-26-0001", "X-Quang ngực thẳng",
                    "IMAGING", Instant.parse("2026-09-28T02:45:00Z"), null, "Không thấy tổn thương",
                    List.of(new PatientEncounterDetailResponse.Attachment("ATT-26-0001", "xquang.pdf",
                            "application/pdf", 20480)))));

    @Test
    @DisplayName("A patient lists their completed visits: 200, the page, its metadata, and nothing cacheable")
    void listEncounters() throws Exception {
        when(encounterService.listCompletedEncounters(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(SUMMARY), PageRequest.of(0, 10), 1));

        mockMvc.perform(get(ENCOUNTERS_URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data[0].encounterId").value("PK-26-0128"))
                .andExpect(jsonPath("$.data[0].examDate").value("2026-09-28"))
                .andExpect(jsonPath("$.data[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data[0].doctorName").value("Phan Huỳnh Hùng"))
                .andExpect(jsonPath("$.data[0].departmentName").value("Khoa Tim mạch"))
                .andExpect(jsonPath("$.data[0].diagnosis.icd10Code").value("I10"))
                .andExpect(jsonPath("$.pagination.totalElements").value(1))
                .andExpect(jsonPath("$.pagination.page").value(0));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(encounterService).listCompletedEncounters(eq(TestTokens.USER_ID), eq(null), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("A page or size outside the limits is 400 and never reaches the service")
    void listEncountersValidation() throws Exception {
        for (String[] query : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "51"}}) {
            mockMvc.perform(get(ENCOUNTERS_URL).param(query[0], query[1]).with(TestTokens.access(Role.PATIENT)))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(encounterService);
    }

    @Test
    @DisplayName("A patient opens one visit: the doctor, the diagnosis, the conclusion and the instructions apart, "
            + "the prescriptions and the results with their files")
    void encounterDetail() throws Exception {
        when(encounterService.getCompletedEncounter(any(), any(), eq("PK-26-0128"))).thenReturn(DETAIL);

        mockMvc.perform(get(ENCOUNTERS_URL + "/PK-26-0128").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.encounterId").value("PK-26-0128"))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.doctor.fullName").value("Phan Huỳnh Hùng"))
                .andExpect(jsonPath("$.data.doctor.departmentName").value("Khoa Tim mạch"))
                .andExpect(jsonPath("$.data.diagnosis.diseaseName").value("Bệnh tăng huyết áp vô căn (nguyên phát)"))
                .andExpect(jsonPath("$.data.conclusion").value("Bệnh nhân tuân thủ phác đồ thuốc, tái khám sau 30 ngày."))
                .andExpect(jsonPath("$.data.doctorInstructions").value("Hạn chế ăn mặn."))
                .andExpect(jsonPath("$.data.prescriptions[0].medicines[0].medicationName").value("Amlodipine"))
                .andExpect(jsonPath("$.data.prescriptions[0].medicines[0].strength").value("5mg"))
                .andExpect(jsonPath("$.data.prescriptions[0].medicines[0].quantity").value(30))
                .andExpect(jsonPath("$.data.prescriptions[0].medicines[0].unit").value("Viên"))
                .andExpect(jsonPath("$.data.paraclinicalResults[0].serviceName").value("X-Quang ngực thẳng"))
                .andExpect(jsonPath("$.data.paraclinicalResults[0].attachments[0].fileName").value("xquang.pdf"))
                .andExpect(jsonPath("$.data.paraclinicalResults[0].attachments[0].filePath").doesNotExist());

        verify(encounterService).getCompletedEncounter(TestTokens.USER_ID, null, "PK-26-0128");
    }

    @Test
    @DisplayName("A visit that is not the patient's, not completed or unknown is 404 with PAT_015")
    void encounterNotFound() throws Exception {
        when(encounterService.getCompletedEncounter(any(), any(), any()))
                .thenThrow(new AppException(PatientErrorCode.PORTAL_ENCOUNTER_NOT_FOUND));

        mockMvc.perform(get(ENCOUNTERS_URL + "/PK-26-9999").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_015"));
    }

    @Test
    @DisplayName("Only a patient may read the visits: staff get 403, and without a token it is 401")
    void encountersOnlyForPatients() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get(ENCOUNTERS_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(get(ENCOUNTERS_URL + "/PK-26-0128").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(ENCOUNTERS_URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(encounterService);
    }

    // ---------------- inpatient admissions ----------------

    private static final String INPATIENT_URL = "/api/v1/patient/inpatient-records";
    private static final PatientInpatientSummaryResponse ADMISSION = new PatientInpatientSummaryResponse("BA-26-0041",
            "Khoa Nội trú chung", LocalDate.of(2026, 8, 12), LocalDate.of(2026, 8, 18), "DISCHARGED",
            "Viêm phổi, không xác định tác nhân", new DiagnosisResponse("J18", "Viêm phổi, tác nhân không xác định"),
            "Ổn định, tiếp tục uống thuốc theo đơn");

    @Test
    @DisplayName("A patient lists their inpatient admissions: 200, the page, its metadata, and nothing cacheable")
    void listInpatientRecords() throws Exception {
        when(inpatientService.listDischargedAdmissions(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(ADMISSION), PageRequest.of(0, 10), 1));

        mockMvc.perform(get(INPATIENT_URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data[0].inpatientId").value("BA-26-0041"))
                .andExpect(jsonPath("$.data[0].departmentName").value("Khoa Nội trú chung"))
                .andExpect(jsonPath("$.data[0].admittedAt").value("2026-08-12"))
                .andExpect(jsonPath("$.data[0].dischargedAt").value("2026-08-18"))
                .andExpect(jsonPath("$.data[0].status").value("DISCHARGED"))
                .andExpect(jsonPath("$.data[0].admissionDiagnosis").value("Viêm phổi, không xác định tác nhân"))
                .andExpect(jsonPath("$.data[0].diagnosis.icd10Code").value("J18"))
                .andExpect(jsonPath("$.data[0].dischargeConclusion").value("Ổn định, tiếp tục uống thuốc theo đơn"))
                .andExpect(jsonPath("$.pagination.totalElements").value(1));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(inpatientService).listDischargedAdmissions(eq(TestTokens.USER_ID), eq(null), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("A page or size outside the limits is 400 and never reaches the service")
    void listInpatientRecordsValidation() throws Exception {
        for (String[] query : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "51"}}) {
            mockMvc.perform(get(INPATIENT_URL).param(query[0], query[1]).with(TestTokens.access(Role.PATIENT)))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(inpatientService);
    }

    @Test
    @DisplayName("Another patient asked for in the query is handed to the service, which refuses it with PAT_013")
    void inpatientOfAnotherPatient() throws Exception {
        when(inpatientService.listDischargedAdmissions(any(), eq("BN-26-0002"), any()))
                .thenThrow(new AppException(PatientErrorCode.HEALTH_RECORD_ACCESS_FORBIDDEN));

        mockMvc.perform(get(INPATIENT_URL).param("patientId", "BN-26-0002").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_013"));
    }

    @Test
    @DisplayName("Only a patient may read the admissions: staff get 403, and without a token it is 401")
    void inpatientOnlyForPatients() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get(INPATIENT_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(INPATIENT_URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(inpatientService);
    }

    // ---------------- medicines taken now ----------------

    private static final String MEDICATIONS_URL = "/api/v1/patient/medications/current";
    private static final PatientMedicationResponse MEDICINE = new PatientMedicationResponse("Amlodipine",
            "Amlodipine besylate", "5mg", "1 viên/ngày", "Uống vào buổi sáng sau ăn", "ORAL", 30, "Viên", 30,
            LocalDate.of(2026, 9, 28), LocalDate.of(2026, 10, 27), 17, "ACTIVE", "DT-26-0001", "PK-26-0128",
            "Phan Huỳnh Hùng");

    @Test
    @DisplayName("A patient lists the medicines they take now: 200, the page, its metadata, and nothing cacheable")
    void currentMedications() throws Exception {
        when(medicationService.listCurrent(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(MEDICINE), PageRequest.of(0, 10), 1));

        mockMvc.perform(get(MEDICATIONS_URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data[0].medicationName").value("Amlodipine"))
                .andExpect(jsonPath("$.data[0].strength").value("5mg"))
                .andExpect(jsonPath("$.data[0].usageFrequency").value("1 viên/ngày"))
                .andExpect(jsonPath("$.data[0].dosageInstructions").value("Uống vào buổi sáng sau ăn"))
                .andExpect(jsonPath("$.data[0].quantity").value(30))
                .andExpect(jsonPath("$.data[0].unit").value("Viên"))
                .andExpect(jsonPath("$.data[0].startDate").value("2026-09-28"))
                .andExpect(jsonPath("$.data[0].endDate").value("2026-10-27"))
                .andExpect(jsonPath("$.data[0].daysLeft").value(17))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data[0].prescriptionCode").value("DT-26-0001"))
                .andExpect(jsonPath("$.data[0].encounterId").value("PK-26-0128"))
                .andExpect(jsonPath("$.pagination.totalElements").value(1));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(medicationService).listCurrent(eq(TestTokens.USER_ID), eq(null), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("A page or size outside the limits is 400 and never reaches the service")
    void currentMedicationsValidation() throws Exception {
        for (String[] query : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "51"}}) {
            mockMvc.perform(get(MEDICATIONS_URL).param(query[0], query[1]).with(TestTokens.access(Role.PATIENT)))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(medicationService);
    }

    @Test
    @DisplayName("Another patient asked for in the query is handed to the service, which refuses it with PAT_013")
    void medicationsOfAnotherPatient() throws Exception {
        when(medicationService.listCurrent(any(), eq("BN-26-0002"), any()))
                .thenThrow(new AppException(PatientErrorCode.HEALTH_RECORD_ACCESS_FORBIDDEN));

        mockMvc.perform(get(MEDICATIONS_URL).param("patientId", "BN-26-0002").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_013"));
    }

    @Test
    @DisplayName("Only a patient may read the medicines: staff get 403, and without a token it is 401")
    void medicationsOnlyForPatients() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get(MEDICATIONS_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(MEDICATIONS_URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(medicationService);
    }

    // ---------------- paraclinical results ----------------

    private static final String RESULTS_URL = "/api/v1/patient/paraclinical-results";
    private static final PatientParaclinicalResultSummaryResponse RESULT = new PatientParaclinicalResultSummaryResponse(
            "CTCLS-26-0001", "CLS-26-0001", "Điện tâm đồ ECG thường quy", "IMAGING", LocalDate.of(2026, 9, 28),
            "COMPLETED", "PK-26-0128", 1);
    private static final PatientParaclinicalResultDetailResponse RESULT_DETAIL =
            new PatientParaclinicalResultDetailResponse("CTCLS-26-0001", "CLS-26-0001", "Điện tâm đồ ECG thường quy",
                    "IMAGING", Instant.parse("2026-09-28T03:45:00Z"), "COMPLETED", "PK-26-0128", "Phan Huỳnh Hùng",
                    null, "Nhịp xoang đều, tần số 72 lần/phút. Trục tim bình thường.",
                    List.of(new PatientParaclinicalResultDetailResponse.Attachment("att_01", "ecg.png", "image/png",
                            20480)));

    @Test
    @DisplayName("A patient lists their paraclinical results: 200, the page, its metadata, and nothing cacheable")
    void listParaclinicalResults() throws Exception {
        when(paraclinicalService.listPublishedResults(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(RESULT), PageRequest.of(0, 1), 4));

        mockMvc.perform(get(RESULTS_URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data[0].detailId").value("CTCLS-26-0001"))
                .andExpect(jsonPath("$.data[0].orderId").value("CLS-26-0001"))
                .andExpect(jsonPath("$.data[0].serviceName").value("Điện tâm đồ ECG thường quy"))
                .andExpect(jsonPath("$.data[0].serviceType").value("IMAGING"))
                .andExpect(jsonPath("$.data[0].completedAt").value("2026-09-28"))
                .andExpect(jsonPath("$.data[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.data[0].encounterId").value("PK-26-0128"))
                .andExpect(jsonPath("$.data[0].attachmentCount").value(1))
                .andExpect(jsonPath("$.pagination.totalElements").value(4));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(paraclinicalService).listPublishedResults(eq(TestTokens.USER_ID), eq(null), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
    }

    @Test
    @DisplayName("A page or size outside the limits is 400 and never reaches the service")
    void listParaclinicalResultsValidation() throws Exception {
        for (String[] query : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "51"}}) {
            mockMvc.perform(get(RESULTS_URL).param(query[0], query[1]).with(TestTokens.access(Role.PATIENT)))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(paraclinicalService);
    }

    @Test
    @DisplayName("A patient opens one result: the conclusion, the doctor, and the files described without any path")
    void paraclinicalResultDetail() throws Exception {
        when(paraclinicalService.getPublishedResult(any(), any(), eq("CTCLS-26-0001"))).thenReturn(RESULT_DETAIL);

        mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-0001").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.detailId").value("CTCLS-26-0001"))
                .andExpect(jsonPath("$.data.orderId").value("CLS-26-0001"))
                .andExpect(jsonPath("$.data.orderedBy").value("Phan Huỳnh Hùng"))
                .andExpect(jsonPath("$.data.qualitativeConclusion")
                        .value("Nhịp xoang đều, tần số 72 lần/phút. Trục tim bình thường."))
                .andExpect(jsonPath("$.data.attachments[0].attachmentId").value("att_01"))
                .andExpect(jsonPath("$.data.attachments[0].fileName").value("ecg.png"))
                .andExpect(jsonPath("$.data.attachments[0].mimeType").value("image/png"))
                .andExpect(jsonPath("$.data.attachments[0].sizeBytes").value(20480))
                .andExpect(jsonPath("$.data.attachments[0].filePath").doesNotExist())
                .andExpect(jsonPath("$.data.attachments[0].url").doesNotExist());

        verify(paraclinicalService).getPublishedResult(TestTokens.USER_ID, null, "CTCLS-26-0001");
    }

    @Test
    @DisplayName("A result that is not the patient's, not confirmed or unknown is 404 with PAT_016")
    void paraclinicalResultNotFound() throws Exception {
        when(paraclinicalService.getPublishedResult(any(), any(), any()))
                .thenThrow(new AppException(PatientErrorCode.PORTAL_RESULT_NOT_FOUND));

        mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-9999").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_016"));
    }

    @Test
    @DisplayName("A patient asks for the URL of a file: 200, the signed URL with its lifetime, and nothing cacheable")
    void paraclinicalResultFile() throws Exception {
        when(paraclinicalService.downloadUrl(any(), any(), eq("CTCLS-26-0001"), eq("att_01")))
                .thenReturn(new AttachmentDownloadResponse("https://bucket.s3.amazonaws.com/key?X-Amz-Signature=abc",
                        "ecg.png", "image/png", 300));

        mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-0001/attachments/att_01/download-url")
                        .with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.url").value("https://bucket.s3.amazonaws.com/key?X-Amz-Signature=abc"))
                .andExpect(jsonPath("$.data.fileName").value("ecg.png"))
                .andExpect(jsonPath("$.data.mimeType").value("image/png"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300));

        verify(paraclinicalService).downloadUrl(TestTokens.USER_ID, null, "CTCLS-26-0001", "att_01");
    }

    @Test
    @DisplayName("A file that is not the patient's is 404 with PAT_016, and another patient in the query is 403")
    void paraclinicalResultFileRefused() throws Exception {
        when(paraclinicalService.downloadUrl(any(), eq(null), any(), eq("att_99")))
                .thenThrow(new AppException(PatientErrorCode.PORTAL_RESULT_NOT_FOUND));
        when(paraclinicalService.downloadUrl(any(), eq("BN-26-0002"), any(), any()))
                .thenThrow(new AppException(PatientErrorCode.HEALTH_RECORD_ACCESS_FORBIDDEN));

        mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-0001/attachments/att_99/download-url")
                        .with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAT_016"));
        mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-0001/attachments/att_01/download-url")
                        .param("patientId", "BN-26-0002").with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_013"));
    }

    @Test
    @DisplayName("Only a patient may read the results and their files: staff get 403, and without a token it is 401")
    void paraclinicalOnlyForPatients() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE, Role.ADMIN, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(get(RESULTS_URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-0001").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-0001/attachments/att_01/download-url")
                    .with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(RESULTS_URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(RESULTS_URL + "/CTCLS-26-0001/attachments/att_01/download-url"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(paraclinicalService);
    }
}
