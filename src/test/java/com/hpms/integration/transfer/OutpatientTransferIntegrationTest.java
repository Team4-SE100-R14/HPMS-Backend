package com.hpms.integration.transfer;

import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.encounter.EncounterAutoLockService;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.token.JwtTokenService;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The transfer of an outpatient end to end: real tokens, a real PostgreSQL with its triggers, real audit rows. */
class OutpatientTransferIntegrationTest extends AbstractIntegrationTest {

    private static final String DEPARTMENT = "DEP_TRANSFER";
    private static final String INSURANCE_NUMBER = "GD4797912345678";

    private static final String ORDINARY_FORM = """
            {"destinationName":"Bệnh viện Đa khoa Đồng Nai","urgency":"NON_EMERGENCY","reason":"PROFESSIONAL_LEVEL",
             "conditionAtTransfer":"Tỉnh táo, sinh hiệu ổn định","treatmentPlan":"Tiếp tục điều trị nội khoa",
             "transport":"PRIVATE_VEHICLE","explainedTo":"Nguyễn Thị Lan (vợ)"}""";
    private static final String EMERGENCY_FORM = """
            {"destinationName":"Bệnh viện Chợ Rẫy","destinationAddress":"201B Nguyễn Chí Thanh, TP.HCM",
             "destinationContact":{"fullName":"BS. Lê Hoa","phone":"02800000000"},
             "urgency":"EMERGENCY","reason":"BEYOND_CAPABILITY",
             "consultationOpinion":"Cần can thiệp mạch vành, cơ sở chưa có máy DSA",
             "conditionAtTransfer":"Tỉnh, mạch 96, huyết áp 110/70","treatmentPlan":"Can thiệp mạch vành qua da",
             "transport":"AMBULANCE",
             "escort":{"fullName":"Trần Minh Đức","title":"DOCTOR","qualification":"BSCKI Tim mạch"},
             "explainedTo":"Nguyễn Thị Lan (vợ)"}""";
    private static final String ORDINARY_DEPARTURE = "{\"formHandedOver\":true}";
    private static final String EMERGENCY_DEPARTURE = "{\"formHandedOver\":true,"
            + "\"finalCondition\":\"Tỉnh, mạch 92, đủ điều kiện di chuyển\",\"equipmentConfirmed\":true}";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private ClinicalEncounterRepository encounterRepository;
    @Autowired private EncounterAutoLockService autoLockService;
    @Autowired private PiiProtector piiProtector;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    private String doctorToken;

    @BeforeEach
    void setUpDoctor() {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, is_active) "
                + "VALUES (?, 'Khoa Khám bệnh', 'OUTPATIENT', TRUE)", DEPARTMENT);
        jdbc.update("INSERT INTO icd10_diagnosis (icd10_code, disease_name_vi) VALUES ('I21.9', 'Nhồi máu cơ tim cấp') "
                + "ON CONFLICT DO NOTHING");
        doctorToken = doctor("NV-1", DEPARTMENT);
    }

    // ---------------- signing ----------------

    @Test
    @DisplayName("Signing an emergency form keeps the visit open and stores the medical summary of that moment")
    void signsAnEmergencyForm() throws Exception {
        visit("PK-1", "IN_PROGRESS", INSURANCE_NUMBER);

        String transferId = transferIdOf(sign("PK-1", EMERGENCY_FORM, "transfer-key-0001")
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.status").value("ISSUED"))
                .andExpect(jsonPath("$.data.validUntil").isNotEmpty()));

        assertThat(transferId).startsWith("CV-");
        assertThat(encounterStatus("PK-1")).isEqualTo("IN_PROGRESS");
        read("/api/v1/hospital-transfers/" + transferId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.patient.fullName").value("Nguyễn Văn An"))
                .andExpect(content().string(containsString(INSURANCE_NUMBER)))
                .andExpect(jsonPath("$.data.clinicalSummary.diagnosis.icd10Code").value("I21.9"))
                .andExpect(jsonPath("$.data.escort.title").value("DOCTOR"))
                .andExpect(jsonPath("$.data.signedByName").value("Bác sĩ NV-1"));
        assertThat(audits("VIEW", transferId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT change_diff::text FROM system_audit_log WHERE action_type = 'ADD' "
                + "AND target_id = ?", String.class, transferId)).doesNotContain("Chợ Rẫy", "Nguyễn", "mạch");
    }

    @Test
    @DisplayName("The form is filled in with the patient, the results and the tests still awaited")
    void preparesTheForm() throws Exception {
        visit("PK-1", "AWAITING_LAB", null);
        jdbc.update("INSERT INTO paraclinical_service (service_code, service_name, service_type, "
                + "requires_media_attachment, is_active) VALUES ('T-TROP', 'Troponin I', 'LABORATORY', FALSE, TRUE), "
                + "('T-ECG', 'Điện tim', 'LABORATORY', FALSE, TRUE) ON CONFLICT DO NOTHING");
        jdbc.update("INSERT INTO paraclinical_order (order_id, encounter_id) VALUES ('CD-1', 'PK-1')");
        jdbc.update("INSERT INTO paraclinical_order_detail (detail_id, order_id, service_code, service_type, "
                + "detail_status, completed_time, qualitative_conclusion) VALUES "
                + "('CT-1', 'CD-1', 'T-ECG', 'LABORATORY', 'COMPLETED', now(), 'ST chênh lên'), "
                + "('CT-2', 'CD-1', 'T-TROP', 'LABORATORY', 'PENDING', NULL, NULL)");

        read("/api/v1/encounters/PK-1/transfers/draft")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.patient.patientId").value("BN-PK-1"))
                .andExpect(content().string(containsString("ST chênh lên")))
                .andExpect(content().string(containsString("Troponin I")));
        assertThat(countTransfers("PK-1")).isZero();
    }

    @Test
    @DisplayName("The same request sent again gets the first form back; the key with another content is refused")
    void repeatsAreRecognised() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001")
                .andExpect(status().isCreated()));

        assertThat(transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001").andExpect(status().isOk())))
                .isEqualTo(transferId);
        expectRefusal(sign("PK-1", EMERGENCY_FORM, "transfer-key-0001"), 422, "TRF_005");
        expectRefusal(sign("PK-1", ORDINARY_FORM, "transfer-key-0002"), 409, "TRF_002");
        expectRefusal(sign("PK-1", ORDINARY_FORM, null), 400, "CLI_011");
        assertThat(countTransfers("PK-1")).isEqualTo(1);
    }

    @Test
    @DisplayName("An emergency without an escort, an unknown reason and an unfinished examination are refused")
    void incompleteFormsAreRefused() throws Exception {
        visit("PK-1", "IN_PROGRESS", INSURANCE_NUMBER);
        visit("PK-2", "IN_PROGRESS", null);
        signOff("PK-2", "OUTPATIENT_COMPLETED").andExpect(status().isOk());

        sign("PK-1", ORDINARY_FORM.replace("NON_EMERGENCY", "EMERGENCY"), "transfer-key-0001")
                .andExpect(status().isBadRequest());
        sign("PK-1", ORDINARY_FORM.replace("PROFESSIONAL_LEVEL", "SOMETHING"), "transfer-key-0001")
                .andExpect(status().isBadRequest());
        expectRefusal(sign("PK-1", ORDINARY_FORM.replace("\"PROFESSIONAL_LEVEL\"",
                "\"PATIENT_REQUEST\",\"requestedBy\":\"Nguyễn Thị Lan\""), "transfer-key-0001"), 400, "TRF_010");
        expectRefusal(sign("PK-2", ORDINARY_FORM, "transfer-key-0001"), 409, "TRF_004");
        jdbc.update("UPDATE clinical_encounter SET clinical_symptoms = NULL WHERE encounter_id = 'PK-1'");
        expectRefusal(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"), 400, "TRF_009");
        assertThat(countTransfers("PK-1") + countTransfers("PK-2")).isZero();
    }

    @Test
    @DisplayName("Only the doctor of the visit handles its forms; another department does not learn that it exists")
    void onlyTheDoctorOfTheVisit() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));
        String owner = doctorToken;

        doctorToken = doctor("NV-2", DEPARTMENT);
        expectRefusal(sign("PK-1", ORDINARY_FORM, "transfer-key-0002"), 403, "CLI_004");
        expectRefusal(cancel(transferId), 403, "CLI_004");
        doctorToken = doctor("NV-3", "DEP_OTHER");
        expectRefusal(sign("PK-1", ORDINARY_FORM, "transfer-key-0003"), 404, "CLI_001");
        expectRefusal(read("/api/v1/hospital-transfers/" + transferId), 404, "TRF_001");
        doctorToken = account("usr-nurse", "NURSE", DEPARTMENT);
        read("/api/v1/hospital-transfers/" + transferId).andExpect(status().isForbidden());

        doctorToken = owner;
        read("/api/v1/hospital-transfers/" + transferId).andExpect(status().isOk());
    }

    // ---------------- after the form is signed ----------------

    @Test
    @DisplayName("The departure closes the form and the visit and cancels the draft; repeating is harmless")
    void confirmsTheDeparture() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        draftPrescription("DT-1", "PK-1");
        String transferId = transferIdOf(sign("PK-1", EMERGENCY_FORM, "transfer-key-0001"));

        expectRefusal(depart(transferId, ORDINARY_DEPARTURE), 400, "TRF_008");
        depart(transferId, EMERGENCY_DEPARTURE).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DEPARTED"));

        ClinicalEncounter closed = encounterRepository.findById("PK-1").orElseThrow();
        assertThat(closed.getStatus()).isEqualTo("COMPLETED");
        assertThat(closed.getDisposition()).isEqualTo("TRANSFER_OUT");
        assertThat(closed.getIsLocked()).isTrue();
        assertThat(closed.getTreatmentConclusion()).isEqualTo("Can thiệp mạch vành qua da");
        assertThat(prescriptionStatus("DT-1")).isEqualTo("CANCELLED");
        depart(transferId, EMERGENCY_DEPARTURE).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));
        assertThat(audits("LOCK", "PK-1")).isEqualTo(1);
        expectRefusal(cancel(transferId), 409, "TRF_003");
    }

    @Test
    @DisplayName("A patient may leave while results are still awaited; without a form that visit cannot be closed")
    void leavesWhileResultsAreAwaited() throws Exception {
        visit("PK-1", "AWAITING_LAB", null);
        visit("PK-2", "AWAITING_LAB", null);
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));

        depart(transferId, ORDINARY_DEPARTURE).andExpect(status().isOk());

        assertThat(encounterStatus("PK-1")).isEqualTo("COMPLETED");
        assertThatThrownBy(() -> jdbc.update("UPDATE clinical_encounter SET status = 'COMPLETED' "
                + "WHERE encounter_id = 'PK-2'")).isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("A cancelled form leaves the visit as it was and another form can be signed")
    void cancelsAndSignsAgain() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        String first = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));

        cancel(first).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELLED"));
        String second = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0002").andExpect(status().isCreated()));

        assertThat(second).isNotEqualTo(first);
        assertThat(encounterStatus("PK-1")).isEqualTo("IN_PROGRESS");
        expectRefusal(depart(first, ORDINARY_DEPARTURE), 409, "TRF_003");
        read("/api/v1/encounters/PK-1/transfers").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].transferId").value(second));
    }

    @Test
    @DisplayName("A visit is not signed off as a transfer, nor signed off at all while a form is in effect")
    void signOffIsRefused() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);

        expectRefusal(signOff("PK-1", "TRANSFER_OUT"), 422, "TRF_006");
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));
        expectRefusal(signOff("PK-1", "OUTPATIENT_COMPLETED"), 409, "TRF_007");
        cancel(transferId).andExpect(status().isOk());
        signOff("PK-1", "OUTPATIENT_COMPLETED").andExpect(status().isOk());
    }

    @Test
    @DisplayName("While a patient waits to leave, the doctor calls the next one and still sees the first in the list")
    void callsTheNextPatient() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        visit("PK-2", "WAITING", null);

        expectRefusal(call("PK-2"), 409, "ENC_008");
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));
        call("PK-2").andExpect(status().isOk());

        read("/api/v1/encounters/mine").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.encounterId=='PK-1')].issuedTransferId").value(transferId))
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    @DisplayName("The 24-hour job cancels the form of the visit it locks")
    void autoLockCancelsTheForm() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));
        jdbc.update("UPDATE clinical_encounter SET exam_date_time = now() - interval '25 hours' "
                + "WHERE encounter_id = 'PK-1'");

        assertThat(autoLockService.lockOverdueEncounters()).isEqualTo(1);

        assertThat(transferStatus(transferId)).isEqualTo("CANCELLED");
        assertThat(audits("CANCEL", transferId)).isEqualTo(1);
    }

    // ---------------- the database ----------------

    @Test
    @DisplayName("The database refuses to change what was signed and to reopen a form that is final")
    void signedContentIsKept() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));

        assertThatThrownBy(() -> jdbc.update("UPDATE hospital_transfer SET destination_name = 'Khác' "
                + "WHERE transfer_id = ?", transferId)).isInstanceOf(DataAccessException.class);
        cancel(transferId).andExpect(status().isOk());
        assertThatThrownBy(() -> jdbc.update("UPDATE hospital_transfer SET status = 'ISSUED', cancel_reason = NULL, "
                + "cancelled_at = NULL WHERE transfer_id = ?", transferId)).isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("A departure that fails half-way changes nothing")
    void failedDepartureChangesNothing() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        draftPrescription("DT-1", "PK-1");
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));
        jdbc.execute("ALTER TABLE hospital_transfer ADD CONSTRAINT chk_test_no_departure CHECK (status <> 'DEPARTED')");
        try {
            assertThat(depart(transferId, ORDINARY_DEPARTURE).andReturn().getResponse().getStatus())
                    .isGreaterThanOrEqualTo(400);
        } finally {
            jdbc.execute("ALTER TABLE hospital_transfer DROP CONSTRAINT chk_test_no_departure");
        }

        assertThat(transferStatus(transferId)).isEqualTo("ISSUED");
        assertThat(encounterStatus("PK-1")).isEqualTo("IN_PROGRESS");
        assertThat(prescriptionStatus("DT-1")).isEqualTo("DRAFT");
    }

    // ---------------- at the same moment ----------------

    @Test
    @DisplayName("Of two forms signed at the same moment only one is created")
    void twoSignaturesAtOnce() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);

        assertThat(atOnce(() -> statusOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001")),
                () -> statusOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0002")))).containsExactlyInAnyOrder(201, 409);
        assertThat(countTransfers("PK-1")).isEqualTo(1);
    }

    @Test
    @DisplayName("A form and a sign-off at the same moment never both succeed")
    void signatureAndSignOffAtOnce() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);

        List<Integer> answers = atOnce(() -> statusOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001")),
                () -> statusOf(signOff("PK-1", "OUTPATIENT_COMPLETED")));

        assertThat(answers).containsOnlyOnce(409);
        assertThat(countTransfers("PK-1") == 1).isEqualTo("IN_PROGRESS".equals(encounterStatus("PK-1")));
    }

    @Test
    @DisplayName("A cancellation and a departure at the same moment leave the form and the visit in agreement")
    void cancelAndDepartureAtOnce() throws Exception {
        visit("PK-1", "IN_PROGRESS", null);
        String transferId = transferIdOf(sign("PK-1", ORDINARY_FORM, "transfer-key-0001"));

        assertThat(atOnce(() -> statusOf(cancel(transferId)), () -> statusOf(depart(transferId, ORDINARY_DEPARTURE))))
                .containsExactlyInAnyOrder(200, 409);
        assertThat("DEPARTED".equals(transferStatus(transferId)))
                .isEqualTo("COMPLETED".equals(encounterStatus("PK-1")));
    }

    // ---------------- helpers ----------------

    /** Runs both calls at the same moment and returns their answers. */
    private static List<Integer> atOnce(Callable<Integer> first, Callable<Integer> second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> answers = List.of(
                    pool.submit(() -> {
                        start.await();
                        return first.call();
                    }),
                    pool.submit(() -> {
                        start.await();
                        return second.call();
                    }));
            start.countDown();
            return List.of(answers.get(0).get(30, TimeUnit.SECONDS), answers.get(1).get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private static int statusOf(ResultActions answer) {
        return answer.andReturn().getResponse().getStatus();
    }

    private static void expectRefusal(ResultActions answer, int httpStatus, String code) throws Exception {
        answer.andExpect(status().is(httpStatus)).andExpect(content().string(containsString(code)));
    }

    private static String transferIdOf(ResultActions answer) throws Exception {
        return JsonPath.read(answer.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8),
                "$.data.transferId");
    }

    private ResultActions read(String url) throws Exception {
        return mockMvc.perform(get(url).header("Authorization", "Bearer " + doctorToken));
    }

    private ResultActions send(String url, String body, String idempotencyKey) throws Exception {
        var request = post(url).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request);
    }

    private ResultActions sign(String encounterId, String form, String idempotencyKey) throws Exception {
        return send("/api/v1/encounters/" + encounterId + "/transfers", form, idempotencyKey);
    }

    private ResultActions cancel(String transferId) throws Exception {
        return send("/api/v1/hospital-transfers/" + transferId + "/cancel",
                "{\"reason\":\"Nơi nhận hết giường\"}", null);
    }

    private ResultActions depart(String transferId, String body) throws Exception {
        return send("/api/v1/hospital-transfers/" + transferId + "/departure", body, null);
    }

    private ResultActions call(String encounterId) throws Exception {
        return send("/api/v1/encounters/" + encounterId + "/call", "{}", null);
    }

    private ResultActions signOff(String encounterId, String disposition) throws Exception {
        return send("/api/v1/encounters/" + encounterId + "/sign-off",
                "{\"treatmentConclusion\":\"Theo dõi tại nhà, tái khám sau 2 tuần\",\"disposition\":\""
                        + disposition + "\"}", null);
    }

    private String encounterStatus(String encounterId) {
        return jdbc.queryForObject("SELECT status FROM clinical_encounter WHERE encounter_id = ?", String.class,
                encounterId);
    }

    private String transferStatus(String transferId) {
        return jdbc.queryForObject("SELECT status FROM hospital_transfer WHERE transfer_id = ?", String.class,
                transferId);
    }

    private String prescriptionStatus(String prescriptionId) {
        return jdbc.queryForObject("SELECT status FROM prescription WHERE prescription_id = ?", String.class,
                prescriptionId);
    }

    private int countTransfers(String encounterId) {
        return jdbc.queryForObject("SELECT count(*) FROM hospital_transfer WHERE encounter_id = ?", Integer.class,
                encounterId);
    }

    private int audits(String action, String targetId) {
        return jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = ? AND target_id = ?",
                Integer.class, action, targetId);
    }

    /** An account of the role with a token of the department. */
    private String account(String userId, String role, String departmentCode) {
        jdbc.update("INSERT INTO user_account (user_id, username, password_hash, role, is_active) "
                + "VALUES (?, ?, 'not-used', ?, TRUE)", userId, userId, role);
        return jwtTokenService.issueAccessToken(userId, role, "ses_" + UUID.randomUUID(), List.of(departmentCode));
    }

    private String doctor(String staffId, String departmentCode) {
        String token = account("usr-" + staffId, "DOCTOR", departmentCode);
        jdbc.update("INSERT INTO medical_staff (staff_id, account_id, full_name, date_of_birth, gender, phone_number, "
                + "address, role) VALUES (?, ?, ?, '1980-01-01', 'MALE', ?, '1 Lê Lợi', 'DOCTOR')",
                staffId, "usr-" + staffId, "Bác sĩ " + staffId, "phone-" + staffId);
        return token;
    }

    private void draftPrescription(String prescriptionId, String encounterId) {
        jdbc.update("INSERT INTO prescription (prescription_id, prescription_code, encounter_id, doctor_id, status) "
                + "VALUES (?, ?, ?, 'NV-1', 'DRAFT')", prescriptionId, prescriptionId, encounterId);
    }

    /** An examined visit of a new patient; one that waits has no doctor yet. */
    private void visit(String encounterId, String status, String insuranceNumber) {
        new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
            Patient patient = Patient.builder().patientId("BN-" + encounterId).fullName("Nguyễn Văn An")
                    .dateOfBirth(LocalDate.of(1968, 3, 12)).gender("MALE").phoneNumber("phone-" + encounterId)
                    .address("12 Nguyễn Trãi").emergencyContactName("Nguyễn Thị Lan")
                    .healthInsuranceNumber(insuranceNumber == null ? null : piiProtector.encrypt(insuranceNumber))
                    .emergencyContactPhone("contact-" + encounterId).build();
            entityManager.persist(patient);
            HealthRecord record = HealthRecord.builder().recordId("HS-" + encounterId).patient(patient).build();
            entityManager.persist(record);
            entityManager.persist(ClinicalEncounter.builder().encounterId(encounterId).patient(patient)
                    .healthRecord(record).chiefComplaint("Đau ngực trái").status(status).build());
        });
        jdbc.update("UPDATE clinical_encounter SET department_code = ?, "
                + "clinical_symptoms = 'Đau ngực trái lan vai, vã mồ hôi', final_icd10_code = 'I21.9', doctor_id = ? "
                + "WHERE encounter_id = ?",
                DEPARTMENT, "WAITING".equals(status) ? null : "NV-1", encounterId);
    }
}
