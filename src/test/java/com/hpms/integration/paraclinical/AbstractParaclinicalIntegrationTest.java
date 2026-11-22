package com.hpms.integration.paraclinical;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.paraclinical.ParaclinicalService;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.paraclinical.ParaclinicalServiceRepository;
import com.hpms.service.security.token.JwtTokenService;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Shared set-up of the paraclinical integration tests: staff with real tokens, patients, encounters and a small
 * service catalog, all created through the repositories of the running application.
 */
abstract class AbstractParaclinicalIntegrationTest extends AbstractIntegrationTest {

    protected static final String LAB_CBC = "T-XN-CBC";
    protected static final String LAB_GLUCOSE = "T-XN-GLU";
    protected static final String IMG_XRAY = "T-CDHA-XQ";
    protected static final String IMG_ULTRASOUND = "T-CDHA-SA";

    @Autowired protected JwtTokenService jwtTokenService;
    @Autowired protected UserAccountRepository userRepository;
    @Autowired protected MedicalStaffRepository staffRepository;
    @Autowired protected ClinicalEncounterRepository encounterRepository;
    @Autowired protected ParaclinicalOrderRepository orderRepository;
    @Autowired protected ParaclinicalOrderDetailRepository detailRepository;
    @Autowired protected ParaclinicalServiceRepository serviceRepository;
    @Autowired protected SystemAuditLogRepository auditLogRepository;
    @Autowired protected EntityManager entityManager;
    @Autowired protected PlatformTransactionManager transactionManager;

    /** A signed-in member of staff: the account, the staff profile and an access token. */
    protected record Staff(UserAccount user, MedicalStaff staff, String token) {
        public String staffId() {
            return staff.getStaffId();
        }
    }

    // ------------------------------------------------------------------
    // Data
    // ------------------------------------------------------------------

    protected Staff staff(String role) {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
        MedicalStaff profile = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(user).fullName("Test " + role)
                .dateOfBirth(LocalDate.of(1985, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role(role).build());
        String token = jwtTokenService.issueAccessToken(user.getUserId(), role, "ses_" + UUID.randomUUID(), List.of());
        return new Staff(user, profile, token);
    }

    protected Staff doctor() {
        return staff("DOCTOR");
    }

    protected Staff technician() {
        return staff("PARACLINICAL_TECHNICIAN");
    }

    protected String newPatient() {
        String patientId = "pat_" + UUID.randomUUID();
        inTransaction(() -> {
            Patient patient = Patient.builder()
                    .patientId(patientId).fullName("Test Patient")
                    .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE")
                    .phoneNumber("enc_" + UUID.randomUUID()).address("2 Test Street")
                    .emergencyContactName("Test Contact").emergencyContactPhone("enc_" + UUID.randomUUID())
                    .build();
            entityManager.persist(patient);
            entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build());
            return null;
        });
        return patientId;
    }

    protected String newEncounter(Staff doctor, String status) {
        return newEncounter(newPatient(), doctor, status);
    }

    protected String newEncounter(String patientId, Staff doctor, String status) {
        String encounterId = "enc_" + UUID.randomUUID();
        inTransaction(() -> {
            ClinicalEncounter.ClinicalEncounterBuilder builder = ClinicalEncounter.builder()
                    .encounterId(encounterId)
                    .patient(entityManager.getReference(Patient.class, patientId))
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .doctor(entityManager.getReference(MedicalStaff.class, doctor.staffId()))
                    .chiefComplaint("Sốt cao").status(status);
            if ("COMPLETED".equals(status)) {
                // the database requires a completed encounter to be locked and stamped (chk_encounter_*)
                java.time.Instant now = java.time.Instant.now();
                builder.isLocked(true).completionTime(now).lockedAt(now);
            }
            entityManager.persist(builder.build());
            return null;
        });
        return encounterId;
    }

    /** An encounter in progress that has symptoms and a final ICD-10 diagnosis, so only the paraclinical order can block its sign-off. */
    protected String newReadyEncounter(Staff doctor) {
        String patientId = newPatient();
        String encounterId = "enc_" + UUID.randomUUID();
        inTransaction(() -> {
            Icd10Diagnosis diagnosis = entityManager.find(Icd10Diagnosis.class, "I10");
            if (diagnosis == null) {
                diagnosis = Icd10Diagnosis.builder().icd10Code("I10")
                        .diseaseNameVi("Bệnh tăng huyết áp vô căn (nguyên phát)").build();
                entityManager.persist(diagnosis);
            }
            entityManager.persist(ClinicalEncounter.builder()
                    .encounterId(encounterId)
                    .patient(entityManager.getReference(Patient.class, patientId))
                    .healthRecord(entityManager.getReference(HealthRecord.class, "rec_" + patientId))
                    .doctor(entityManager.getReference(MedicalStaff.class, doctor.staffId()))
                    .chiefComplaint("Sốt cao").status("IN_PROGRESS")
                    .clinicalSymptoms("Ho, sốt 38.5 độ, đau ngực khi hít sâu").finalDiagnosis(diagnosis).build());
            return null;
        });
        return encounterId;
    }

    /** Two laboratory and two imaging services; the imaging ones ask for a file. */
    protected void seedCatalog() {
        serviceRepository.saveAll(List.of(
                service(LAB_CBC, "Công thức máu toàn phần (CBC)", "LABORATORY", false, true),
                service(LAB_GLUCOSE, "Đường huyết", "LABORATORY", false, true),
                service(IMG_XRAY, "Chụp X-quang ngực thẳng", "IMAGING", true, true),
                service(IMG_ULTRASOUND, "Siêu âm ổ bụng tổng quát", "IMAGING", true, true)));
    }

    protected ParaclinicalService service(String code, String name, String type, boolean needsFile, boolean active) {
        return ParaclinicalService.builder().serviceCode(code).serviceName(name).serviceType(type)
                .requiresMediaAttachment(needsFile).isActive(active).build();
    }

    // ------------------------------------------------------------------
    // Requests
    // ------------------------------------------------------------------

    protected ResultActions placeOrder(Staff doctor, String encounterId, String diagnosis, String... serviceCodes)
            throws Exception {
        StringBuilder codes = new StringBuilder();
        for (String code : serviceCodes) {
            codes.append(codes.isEmpty() ? "" : ",").append('"').append(code).append('"');
        }
        return mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/paraclinical-orders")
                .header("Authorization", "Bearer " + doctor.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"provisionalDiagnosis\":\"" + diagnosis + "\",\"serviceCodes\":[" + codes + "]}"));
    }

    /** Like {@link #placeOrder} with an {@code Idempotency-Key} header. */
    protected ResultActions placeOrderWithKey(Staff doctor, String encounterId, String key, String diagnosis,
                                              String... serviceCodes) throws Exception {
        StringBuilder codes = new StringBuilder();
        for (String code : serviceCodes) {
            codes.append(codes.isEmpty() ? "" : ",").append('"').append(code).append('"');
        }
        return mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/paraclinical-orders")
                .header("Authorization", "Bearer " + doctor.token())
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"provisionalDiagnosis\":\"" + diagnosis + "\",\"serviceCodes\":[" + codes + "]}"));
    }

    /** Every order of the encounter. */
    protected ResultActions readOrders(Staff who, String encounterId) throws Exception {
        return mockMvc.perform(get("/api/v1/encounters/" + encounterId + "/paraclinical-orders")
                .header("Authorization", "Bearer " + who.token()));
    }

    protected ResultActions readOrder(Staff who, String encounterId, String orderId) throws Exception {
        return mockMvc.perform(get("/api/v1/encounters/" + encounterId + "/paraclinical-orders/" + orderId)
                .header("Authorization", "Bearer " + who.token()));
    }

    /** The doctor confirms having read the results of the order. */
    protected ResultActions acknowledge(Staff doctor, String encounterId, String orderId) throws Exception {
        return mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/paraclinical-orders/" + orderId
                + "/acknowledge").header("Authorization", "Bearer " + doctor.token()));
    }

    /** Orders the given services as the encounter's own doctor and returns the id of the order that is open now. */
    protected String orderOf(Staff doctor, String encounterId, String... serviceCodes) throws Exception {
        placeOrder(doctor, encounterId, "Nghi ngờ viêm phổi", serviceCodes);
        return orderRepository.findOpenByEncounterId(encounterId).orElseThrow().getOrderId();
    }

    /** A technician takes every line of the order and saves a result for each, so the order is complete. */
    protected void completeAll(Staff technician, String orderId) throws Exception {
        for (String line : detailIds(orderId)) {
            accept(technician, line).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
            saveResult(technician, line, "Kết quả " + line, null)
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        }
    }

    /** The codes of the order's service lines, in the order they were requested. */
    protected List<String> detailIds(String orderId) {
        return inTransaction(() -> detailRepository.findByOrderId(orderId).stream()
                .map(detail -> detail.getDetailId()).toList());
    }

    protected ResultActions accept(Staff who, String detailId) throws Exception {
        return mockMvc.perform(post("/api/v1/paraclinical/details/" + detailId + "/accept")
                .header("Authorization", "Bearer " + who.token()));
    }

    protected ResultActions saveResult(Staff who, String detailId, String quantitative, String qualitative)
            throws Exception {
        return mockMvc.perform(post("/api/v1/paraclinical/details/" + detailId + "/result")
                .header("Authorization", "Bearer " + who.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantitativeResult\":" + quote(quantitative) + ",\"qualitativeConclusion\":"
                        + quote(qualitative) + "}"));
    }

    protected ResultActions signOff(Staff doctor, String encounterId, String conclusion) throws Exception {
        return mockMvc.perform(post("/api/v1/encounters/" + encounterId + "/sign-off")
                .header("Authorization", "Bearer " + doctor.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"treatmentConclusion\":\"" + conclusion + "\"}"));
    }

    private static String quote(String text) {
        return text == null ? "null" : "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    /** {@code query} is the query string without the question mark, for example {@code type=IMAGING}. */
    protected ResultActions worklist(Staff who, String query) throws Exception {
        return mockMvc.perform(get("/api/v1/paraclinical/worklist" + (query.isEmpty() ? "" : "?" + query))
                .header("Authorization", "Bearer " + who.token()));
    }

    protected List<SystemAuditLog> audits(String action, String targetId) {
        return auditLogRepository.findAll().stream()
                .filter(entry -> action.equals(entry.getActionType()) && targetId.equals(entry.getTargetId()))
                .toList();
    }

    protected <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }
}
