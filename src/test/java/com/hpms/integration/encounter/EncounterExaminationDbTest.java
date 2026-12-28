package com.hpms.integration.encounter;

import com.hpms.converter.PiiStringConverter;
import com.hpms.dto.request.encounter.SaveExaminationRequest;
import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.response.encounter.ExaminationResponse;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.EncounterDiagnosisRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.impl.EncounterExaminationServiceImpl;
import com.hpms.service.encounter.impl.EncounterSignOffServiceImpl;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.support.TestContainers;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * Saving an examination against a real PostgreSQL and the migrated schema: the columns it writes, the foreign keys to
 * the ICD-10 catalog, the lock that refuses a signed visit, and above all that what a save writes is what the sign-off
 * of the other use case reads. A JPA slice (no web, no Redis): each test rolls back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PiiStringConverter.class, EncounterExaminationDbTest.CipherConfig.class})
class EncounterExaminationDbTest {

    @TestConfiguration
    static class CipherConfig {
        @Bean
        PiiCipher piiCipher() {
            return new AesGcmPiiCipher(new byte[32]);
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        var postgres = TestContainers.postgres();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    private static final Instant NOW = Instant.parse("2026-11-27T03:20:00Z");
    private static final String ENCOUNTER = "PK-1";
    private final Caller caller = new Caller("usr_doctor", "DOCTOR", Set.of("DEP_T"));

    @Autowired private ClinicalEncounterRepository encounters;
    @Autowired private EncounterDiagnosisRepository encounterDiagnoses;
    @Autowired private Icd10DiagnosisRepository icd10;
    @Autowired private MedicalStaffRepository staff;
    @Autowired private ParaclinicalOrderRepository orders;
    @Autowired private PrescriptionRepository prescriptions;
    @Autowired private HospitalTransferRepository transfers;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;

    private AccountAuditRecorder audit;
    private EncounterExaminationServiceImpl examination;
    private EncounterSignOffServiceImpl signOff;

    @BeforeEach
    void setUp() {
        audit = Mockito.mock(AccountAuditRecorder.class);
        // the account of the doctor is not what is tested, so who NV-A is, is told to the policy directly
        MedicalStaffRepository accounts = Mockito.mock(MedicalStaffRepository.class);
        Mockito.when(accounts.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.of("NV-A"));
        EncounterAccessPolicy policy = new EncounterAccessPolicy(accounts, encounters);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        byte[] key = new byte[32];
        PiiProtector protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
        examination = new EncounterExaminationServiceImpl(encounters, encounterDiagnoses, icd10, policy, audit,
                protector, clock, transactionManager);
        signOff = new EncounterSignOffServiceImpl(encounters, orders, prescriptions, transfers, staff, policy, audit,
                clock, transactionManager);

        jdbc.update("INSERT INTO department (department_code, department_name, department_type, is_active) "
                + "VALUES ('DEP_T', 'Khoa Khám ngoại trú', 'OUTPATIENT', TRUE)");
        jdbc.update("INSERT INTO medical_staff (staff_id, full_name, date_of_birth, gender, phone_number, address, "
                + "role, department_code) VALUES ('NV-A', 'Bác sĩ A', DATE '1980-01-01', 'MALE', '0900000001', "
                + "'Hà Nội', 'DOCTOR', 'DEP_T')");
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, citizen_id, phone_number, "
                + "phone_number_hash, health_insurance_number, emergency_contact_name, emergency_contact_phone) "
                + "VALUES ('BN-1', 'Nguyễn Văn An', DATE '1985-08-15', 'MALE', ?, ?, 'hash-1', ?, 'Người thân', ?)",
                protector.encrypt("079085000123"), protector.encrypt("0901234567"),
                protector.encrypt("DN4791234567890"), protector.encrypt("0900000009"));
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES ('rec-1', 'BN-1')");
        jdbc.update("INSERT INTO icd10_diagnosis (icd10_code, disease_name_vi, disease_name_en, is_active) VALUES "
                + "('J06', 'Nhiễm trùng đường hô hấp trên cấp', 'Acute upper respiratory infections', TRUE), "
                + "('J18', 'Viêm phổi, tác nhân không xác định', 'Pneumonia', TRUE), "
                + "('Z99', 'Mã đã ngừng dùng', 'Retired', FALSE)");
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, exam_date_time, "
                        + "chief_complaint, acuity_category, priority_level, department_code, queue_number, queue_date, "
                        + "status, started_at) VALUES (?, 'BN-1', 'rec-1', 'NV-A', ?, 'Sốt cao liên tục 3 ngày', "
                        + "'NON_EMERGENCY', 2, 'DEP_T', 3, DATE '2026-11-27', 'IN_PROGRESS', ?)",
                ENCOUNTER, Timestamp.from(NOW.minusSeconds(3600)), Timestamp.from(NOW.minusSeconds(900)));
    }

    private static SaveExaminationRequest request(String chief, String symptoms, String preliminary, String fin) {
        return new SaveExaminationRequest(chief, symptoms, preliminary, fin);
    }

    private String column(String column) {
        entityManager.flush();
        return jdbc.queryForObject("SELECT " + column + "::text FROM clinical_encounter WHERE encounter_id = ?",
                String.class, ENCOUNTER);
    }

    @Test
    @DisplayName("A save writes the reason, the symptoms and both diagnoses to the visit's row, and leaves its status alone")
    void saveWritesTheColumns() {
        ExaminationResponse response = examination.save(caller, ENCOUNTER, request("Sốt cao, ho 3 ngày",
                "Sốt cao, ho nhiều có đờm", "J06", "J18"));

        assertThat(column("chief_complaint")).isEqualTo("Sốt cao, ho 3 ngày");
        assertThat(column("clinical_symptoms")).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(column("preliminary_icd10_code")).isEqualTo("J06");
        assertThat(column("final_icd10_code")).isEqualTo("J18");
        assertThat(column("status")).isEqualTo("IN_PROGRESS");
        assertThat(column("doctor_id")).isEqualTo("NV-A");
        assertThat(column("is_locked")).isEqualTo("false");
        assertThat(response.finalDiagnosis().diseaseName()).isEqualTo("Viêm phổi, tác nhân không xác định");
        assertThat(response.savedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("A save that sends one field changes only that field, and a draft is read back as it was saved")
    void partialSaveAndRead() {
        examination.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều có đờm", "J06", null));
        examination.save(caller, ENCOUNTER, request(null, null, null, "J18"));

        ExaminationResponse draft = examination.read(caller, ENCOUNTER);

        assertThat(draft.clinicalSymptoms()).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(draft.preliminaryDiagnosis().icd10Code()).isEqualTo("J06");
        assertThat(draft.finalDiagnosis().icd10Code()).isEqualTo("J18");
        assertThat(draft.chiefComplaint()).isEqualTo("Sốt cao liên tục 3 ngày");
        assertThat(draft.patient().fullName()).isEqualTo("Nguyễn Văn An");
        assertThat(draft.patient().age()).isEqualTo(41);
        assertThat(draft.patient().citizenIdMasked()).isEqualTo("079xxxxxx123");
        assertThat(draft.patient().phoneNumberMasked()).isEqualTo("090xxxx567");
        assertThat(draft.patient().healthInsuranceNumber()).isEqualTo("DN4791234567890");
        assertThat(draft.patient().emergencyContactName()).isEqualTo("Người thân");
        assertThat(draft.patient().emergencyContactPhoneMasked()).isEqualTo("090xxxx009");
        assertThat(draft.queueNumber()).isEqualTo(3);
        assertThat(draft.editable()).isTrue();
    }

    @Test
    @DisplayName("A code that is not in the catalog, or is out of use, is refused and nothing is written")
    void codeNotInTheCatalog() {
        assertThatThrownBy(() -> examination.save(caller, ENCOUNTER, request(null, null, "J99", null)))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_003"));
        assertThatThrownBy(() -> examination.save(caller, ENCOUNTER, request(null, null, null, "Z99")))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_003"));

        assertThat(column("preliminary_icd10_code")).isNull();
        assertThat(column("final_icd10_code")).isNull();
    }

    @Test
    @DisplayName("A diagnosis can be cleared and replaced by another code")
    void clearAndReplace() {
        examination.save(caller, ENCOUNTER, request(null, null, "J06", "J06"));
        examination.save(caller, ENCOUNTER, request(null, null, "", "J18"));

        assertThat(column("preliminary_icd10_code")).isNull();
        assertThat(column("final_icd10_code")).isEqualTo("J18");
    }

    @Test
    @DisplayName("What a save writes is what the sign-off reads: with symptoms and a final diagnosis the visit is signed and locked")
    void signOffReadsWhatWasSaved() {
        examination.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều có đờm", "J06", "J18"));

        signOff.signOff(ENCOUNTER, new SignOffRequest("Viêm phổi, điều trị ngoại trú"), "usr_doctor");

        assertThat(column("status")).isEqualTo("COMPLETED");
        assertThat(column("is_locked")).isEqualTo("true");
        assertThat(column("treatment_conclusion")).isEqualTo("Viêm phổi, điều trị ngoại trú");
        assertThat(column("clinical_symptoms")).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(column("final_icd10_code")).isEqualTo("J18");
        assertThat(column("preliminary_icd10_code")).isEqualTo("J06");
    }

    @Test
    @DisplayName("Without what a save writes the sign-off refuses: no symptoms is CLI_007, no final diagnosis is CLI_005")
    void signOffRefusesWithoutIt() {
        assertThatThrownBy(() -> signOff.signOff(ENCOUNTER, new SignOffRequest("Kết luận"), "usr_doctor"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_007"));

        examination.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều có đờm", "J06", null));
        assertThatThrownBy(() -> signOff.signOff(ENCOUNTER, new SignOffRequest("Kết luận"), "usr_doctor"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_005"));

        // the preliminary diagnosis alone is not the diagnosis the sign-off needs
        assertThat(column("status")).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("After the sign-off a save is refused with CLI_002 and the doctor still reads the signed visit, not editable")
    void signedVisitIsLocked() {
        examination.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều có đờm", "J06", "J18"));
        signOff.signOff(ENCOUNTER, new SignOffRequest("Viêm phổi, điều trị ngoại trú"), "usr_doctor");

        assertThatThrownBy(() -> examination.save(caller, ENCOUNTER, request(null, "Đổi triệu chứng", null, null)))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_002"));

        ExaminationResponse signed = examination.read(caller, ENCOUNTER);
        assertThat(signed.status()).isEqualTo("COMPLETED");
        assertThat(signed.editable()).isFalse();
        assertThat(signed.clinicalSymptoms()).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(column("clinical_symptoms")).isEqualTo("Sốt cao, ho nhiều có đờm");
    }

    @Test
    @DisplayName("A change is recorded in the audit log once, and saving the same content again records nothing more")
    void auditedOnlyWhenChanged() {
        SaveExaminationRequest same = request(null, "Sốt cao, ho nhiều có đờm", "J06", null);

        examination.save(caller, ENCOUNTER, same);
        examination.save(caller, ENCOUNTER, same);

        Mockito.verify(audit, Mockito.times(1)).record(Mockito.eq("usr_doctor"), Mockito.eq("UPDATE"),
                Mockito.eq("clinical_encounter"), Mockito.eq(ENCOUNTER), anyString());
    }

    @Test
    @DisplayName("Persists multiple ICD-10 diagnoses per stage and locks encounter_diagnosis rows on sign-off")
    void multipleDiagnosesPersistAndLockOnSignOff() {
        jdbc.update("INSERT INTO icd10_diagnosis (icd10_code, disease_name_vi, disease_name_en, is_active) VALUES "
                + "('I10', 'Bệnh tăng huyết áp vô căn', 'Essential hypertension', TRUE), "
                + "('E11', 'Đái tháo đường typ 2', 'Type 2 diabetes mellitus', TRUE)");

        SaveExaminationRequest multi = new SaveExaminationRequest(
                null, "Sốt cao, ho nhiều có đờm", "J06", "J18",
                List.of("I10"), List.of("I10", "E11"));
        ExaminationResponse saved = examination.save(caller, ENCOUNTER, multi);
        entityManager.flush();
        entityManager.clear();

        assertThat(saved.preliminaryDiagnosis().icd10Code()).isEqualTo("J06");
        assertThat(saved.secondaryPreliminaryDiagnoses())
                .extracting(ExaminationResponse.Diagnosis::icd10Code).containsExactly("I10");
        assertThat(saved.finalDiagnosis().icd10Code()).isEqualTo("J18");
        assertThat(saved.secondaryFinalDiagnoses())
                .extracting(ExaminationResponse.Diagnosis::icd10Code).containsExactly("I10", "E11");

        signOff.signOff(ENCOUNTER, new SignOffRequest("Viêm phổi kèm tăng huyết áp và đái tháo đường"), "usr_doctor");
        entityManager.flush();

        // Immutability trigger blocks direct mutation of encounter_diagnosis after sign-off
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO encounter_diagnosis (encounter_id, diagnosis_stage, icd10_code, is_primary, display_order) "
                        + "VALUES (?, 'FINAL', 'J06', FALSE, 3)", ENCOUNTER))
                .isInstanceOf(Exception.class);
    }
}
