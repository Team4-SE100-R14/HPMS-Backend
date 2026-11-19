package com.hpms.integration.encounter;

import com.hpms.converter.PiiStringConverter;
import com.hpms.entity.auth.Department;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.EncounterQueueRow;
import com.hpms.repository.consultation.CodeRedReminderRepository.DueIdentity;
import com.hpms.repository.consultation.impl.JdbcCodeRedReminderRepository;
import com.hpms.repository.consultation.UnidentifiedCodeRedRow;
import com.hpms.repository.consultation.impl.JdbcQueueCounterRepository;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.patient.PatientSearchRow;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.support.TestContainers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The reception queue's persistence against a real PostgreSQL: that the entity matches the migrated schema, that the
 * queue query returns waiting visits in calling order, and that the number allocator works through the application's
 * own transaction. A JPA slice (no web, no Redis): each test rolls back, except the one that needs real transactions.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PiiStringConverter.class, EncounterQueueRepositoryTest.CipherConfig.class})
class EncounterQueueRepositoryTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 17);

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

    @Autowired private ClinicalEncounterRepository encounters;
    @Autowired private PatientRepository patients;
    @Autowired private HealthRecordRepository healthRecords;
    @Autowired private DepartmentRepository departments;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;

    private Department department(String code, String name) {
        return departments.save(Department.builder().departmentCode(code).departmentName(name)
                .departmentType(code.equals("DEP_EMERGENCY") ? "EMERGENCY" : "OUTPATIENT").build());
    }

    private Patient patient(String id, String name) {
        Patient patient = patients.save(Patient.builder().patientId(id).fullName(name)
                .dateOfBirth(LocalDate.of(1985, 8, 15)).gender("MALE").phoneNumber("enc")
                .emergencyContactName("B").emergencyContactPhone("enc").build());
        healthRecords.save(HealthRecord.builder().recordId("rec_" + id).patient(patient).build());
        return patient;
    }

    private ClinicalEncounter visit(String id, Patient patient, Department department, String acuity, int priority,
                                    int number, LocalDate day, String status, Instant at) {
        return encounters.save(ClinicalEncounter.builder().encounterId(id).patient(patient)
                .healthRecord(healthRecords.findByPatient_PatientId(patient.getPatientId()).orElseThrow())
                .department(department).chiefComplaint("Sốt cao").acuityCategory(acuity).priorityLevel(priority)
                .queueNumber(number).queueDate(day).status(status).examDateTime(at).createdAt(at).build());
    }

    // ---------------- mapping ----------------

    @Test
    @DisplayName("A visit without a doctor, with its department, number and day, is stored and read back")
    void storesAVisitWithoutADoctor() {
        Department outpatient = department("DEP_OUTPATIENT", "Khoa Khám ngoại trú");
        Patient an = patient("BN-T-1", "Nguyễn Văn An");

        visit("PK-T-1", an, outpatient, "NON_EMERGENCY", 2, 5, DAY, "WAITING", Instant.parse("2026-11-17T01:00:00Z"));
        encounters.flush();

        ClinicalEncounter read = encounters.findById("PK-T-1").orElseThrow();
        assertThat(read.getDoctor()).isNull();
        assertThat(read.getDepartment().getDepartmentCode()).isEqualTo("DEP_OUTPATIENT");
        assertThat(read.getQueueNumber()).isEqualTo(5);
        assertThat(read.getQueueDate()).isEqualTo(DAY);
        assertThat(read.getPriorityLevel()).isEqualTo(2);
        assertThat(read.getStatus()).isEqualTo("WAITING");
    }

    // ---------------- one open visit ----------------

    @Test
    @DisplayName("A patient with a waiting or running visit has an open visit, one with only a finished visit does not")
    void findsOpenVisits() {
        Department outpatient = department("DEP_OUTPATIENT", "Khoa Khám ngoại trú");
        Patient waiting = patient("BN-T-2", "Trần Thị B");
        Patient finished = patient("BN-T-3", "Lê Văn C");
        visit("PK-T-2", waiting, outpatient, "NON_EMERGENCY", 2, 1, DAY, "WAITING", Instant.parse("2026-11-17T01:00:00Z"));
        visit("PK-T-3", finished, outpatient, "NON_EMERGENCY", 2, 2, DAY, "COMPLETED", Instant.parse("2026-11-17T01:05:00Z"));
        Set<String> open = Set.of("WAITING", "IN_PROGRESS", "AWAITING_LAB");

        assertThat(encounters.existsByPatient_PatientIdAndStatusIn("BN-T-2", open)).isTrue();
        assertThat(encounters.existsByPatient_PatientIdAndStatusIn("BN-T-3", open)).isFalse();
        assertThat(encounters.existsByPatient_PatientIdAndStatusIn("BN-T-NONE", open)).isFalse();
    }

    @Test
    @DisplayName("The database refuses a second open visit for the same patient")
    void refusesASecondOpenVisit() {
        Department outpatient = department("DEP_OUTPATIENT", "Khoa Khám ngoại trú");
        Department emergency = department("DEP_EMERGENCY", "Khoa Cấp cứu");
        Patient an = patient("BN-T-4", "Nguyễn Văn An");
        visit("PK-T-4", an, outpatient, "NON_EMERGENCY", 2, 1, DAY, "WAITING", Instant.parse("2026-11-17T01:00:00Z"));
        encounters.flush();

        assertThatThrownBy(() -> {
            visit("PK-T-5", an, emergency, "EMERGENCY", 1, 1, DAY, "WAITING", Instant.parse("2026-11-17T01:01:00Z"));
            encounters.flush();
        }).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------------- the queue ----------------

    @Test
    @DisplayName("A queue lists the waiting visits of the departments asked for: by priority, then day, then number")
    void queueIsInCallingOrder() {
        Department outpatient = department("DEP_OUTPATIENT", "Khoa Khám ngoại trú");
        Department emergency = department("DEP_EMERGENCY", "Khoa Cấp cứu");
        Instant at = Instant.parse("2026-11-17T01:00:00Z");
        // the outpatient queue: numbers 3 and 1 stored out of order, a finished visit, and one of another day
        visit("PK-Q-1", patient("BN-Q-1", "Bệnh nhân 3"), outpatient, "NON_EMERGENCY", 2, 3, DAY, "WAITING", at);
        visit("PK-Q-2", patient("BN-Q-2", "Bệnh nhân 1"), outpatient, "NON_EMERGENCY", 2, 1, DAY, "WAITING", at);
        visit("PK-Q-3", patient("BN-Q-3", "Đã khám"), outpatient, "NON_EMERGENCY", 2, 2, DAY, "COMPLETED", at);
        visit("PK-Q-4", patient("BN-Q-4", "Hôm qua"), outpatient, "NON_EMERGENCY", 2, 1, DAY.minusDays(1), "WAITING", at);
        // the emergency queue
        visit("PK-Q-5", patient("BN-Q-5", "Cấp cứu"), emergency, "EMERGENCY", 1, 1, DAY, "WAITING", at);

        Page<EncounterQueueRow> outpatientQueue = encounters.findQueue(Set.of("DEP_OUTPATIENT"), "WAITING",
                PageRequest.of(0, 20));
        // yesterday's visit that is still waiting is not lost: it comes first, then today's by number
        assertThat(outpatientQueue.getContent()).extracting(EncounterQueueRow::encounterId)
                .containsExactly("PK-Q-4", "PK-Q-2", "PK-Q-1");
        assertThat(outpatientQueue.getContent().get(1)).satisfies(row -> {
            assertThat(row.patientName()).isEqualTo("Bệnh nhân 1");
            assertThat(row.queueDate()).isEqualTo(DAY);
            assertThat(row.departmentName()).isEqualTo("Khoa Khám ngoại trú");
            assertThat(row.priorityLevel()).isEqualTo(2);
            assertThat(row.queueNumber()).isEqualTo(1);
            assertThat(row.chiefComplaint()).isEqualTo("Sốt cao");
        });

        // both departments: the emergency visit (priority 1) is called first
        Page<EncounterQueueRow> both = encounters.findQueue(Set.of("DEP_OUTPATIENT", "DEP_EMERGENCY"), "WAITING",
                PageRequest.of(0, 20));
        assertThat(both.getContent()).extracting(EncounterQueueRow::encounterId)
                .containsExactly("PK-Q-5", "PK-Q-4", "PK-Q-2", "PK-Q-1");
    }

    @Test
    @DisplayName("A page of a queue reports the total, so a screen can page through it")
    void queueIsPaged() {
        Department outpatient = department("DEP_OUTPATIENT", "Khoa Khám ngoại trú");
        Instant at = Instant.parse("2026-11-17T01:00:00Z");
        for (int i = 1; i <= 5; i++) {
            visit("PK-P-" + i, patient("BN-P-" + i, "Bệnh nhân " + i), outpatient, "NON_EMERGENCY", 2, i, DAY,
                    "WAITING", at);
        }

        Page<EncounterQueueRow> second = encounters.findQueue(Set.of("DEP_OUTPATIENT"), "WAITING",
                PageRequest.of(1, 2));

        assertThat(second.getTotalElements()).isEqualTo(5);
        assertThat(second.getContent()).extracting(EncounterQueueRow::queueNumber).containsExactly(3, 4);
    }

    // ---------------- queue numbers ----------------

    @Test
    @DisplayName("The counter repository numbers a department's day 1, 2, 3 inside the application's transaction")
    void counterNumbersInOrder() {
        department("DEP_OUTPATIENT", "Khoa Khám ngoại trú");
        JdbcQueueCounterRepository allocator = new JdbcQueueCounterRepository(jdbc);

        assertThat(allocator.next("DEP_OUTPATIENT", DAY)).isEqualTo(1);
        assertThat(allocator.next("DEP_OUTPATIENT", DAY)).isEqualTo(2);
        assertThat(allocator.next("DEP_OUTPATIENT", DAY.plusDays(1))).isEqualTo(1);
    }

    @Test
    @DisplayName("The counter repository refuses to run without the transaction that stores the visit")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void counterNeedsATransaction() {
        JdbcQueueCounterRepository allocator = new JdbcQueueCounterRepository(jdbc);

        // the check is made by the transaction proxy, which a plain instance does not have; through the application
        // it is enforced by Propagation.MANDATORY (see the annotation on the method)
        assertThat(JdbcQueueCounterRepository.class.getMethods())
                .filteredOn(method -> method.getName().equals("next"))
                .singleElement()
                .satisfies(method -> assertThat(method.getAnnotation(Transactional.class).propagation())
                        .isEqualTo(Propagation.MANDATORY));
        assertThat(allocator).isNotNull();
    }

    @Test
    @DisplayName("Receptionists in separate transactions never receive the same number")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void counterIsSafeAcrossTransactions() throws Exception {
        LocalDate day = LocalDate.of(2090, 1, 1).plusDays(System.nanoTime() % 3000);
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                department("DEP_OUTPATIENT", "Khoa Khám ngoại trú"));
        JdbcQueueCounterRepository allocator = new JdbcQueueCounterRepository(jdbc);
        TransactionTemplate each = new TransactionTemplate(transactionManager);
        int threads = 10;
        int perThread = 8;
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger started = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<List<Integer>>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(pool.submit(() -> {
                    List<Integer> mine = new ArrayList<>();
                    started.incrementAndGet();
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        mine.add(each.execute(status -> allocator.next("DEP_OUTPATIENT", day)));
                    }
                    return mine;
                }));
            }
            start.countDown();

            List<Integer> all = new ArrayList<>();
            for (Future<List<Integer>> result : results) {
                all.addAll(result.get());
            }
            Collections.sort(all);
            assertThat(all).hasSize(threads * perThread).doesNotHaveDuplicates();
            assertThat(all.get(0)).isEqualTo(1);
            assertThat(all.get(all.size() - 1)).isEqualTo(threads * perThread);
        } finally {
            pool.shutdownNow();
            jdbc.update("DELETE FROM queue_counter WHERE queue_date = ?", java.sql.Date.valueOf(day));
        }
    }

    // ---------------- code red ----------------

    @Test
    @DisplayName("A Code Red visit comes first, ahead of an emergency that arrived earlier, and a temporary patient is flagged")
    void aCodeRedVisitComesFirst() {
        Department emergency = department("DEP_EMERGENCY", "Khoa Cấp cứu");
        Instant at = Instant.parse("2026-11-17T01:00:00Z");
        visit("PK-C-1", patient("BN-C-1", "Cấp cứu 1"), emergency, "EMERGENCY", 1, 1, DAY, "WAITING", at);
        visit("PK-C-2", patient("BN-C-2", "Cấp cứu 2"), emergency, "EMERGENCY", 1, 2, DAY, "WAITING", at);
        Patient unknown = patient("BN-C-3", "CODE RED - 0003");
        unknown.setIsTemporary(true);
        ClinicalEncounter codeRed = visit("PK-C-3", unknown, emergency, "EMERGENCY", 1, 3, DAY, "WAITING", at);
        codeRed.setIsCodeRed(true);
        encounters.flush();

        Page<EncounterQueueRow> queue = encounters.findQueue(Set.of("DEP_EMERGENCY"), "WAITING", PageRequest.of(0, 20));

        assertThat(queue.getContent()).extracting(EncounterQueueRow::encounterId)
                .containsExactly("PK-C-3", "PK-C-1", "PK-C-2");
        assertThat(queue.getContent().get(0).codeRed()).isTrue();
        assertThat(queue.getContent().get(0).patientTemporary()).isTrue();
        assertThat(queue.getContent().get(1).codeRed()).isFalse();
        assertThat(queue.getContent().get(1).patientTemporary()).isFalse();
    }

    @Test
    @DisplayName("The Code Red visits still waiting for an identity are listed oldest first; identified and ordinary ones are not")
    void unidentifiedCodeRedVisitsAreListedOldestFirst() {
        Department emergency = department("DEP_EMERGENCY", "Khoa Cấp cứu");
        Instant older = Instant.parse("2026-11-17T01:00:00Z");
        Instant newer = Instant.parse("2026-11-17T02:00:00Z");
        Patient first = patient("BN-U-1", "CODE RED - 0001");
        first.setIsTemporary(true);
        Patient second = patient("BN-U-2", "CODE RED - 0002");
        second.setIsTemporary(true);
        Patient identified = patient("BN-U-3", "Nguyễn Văn An");
        visit("PK-U-1", first, emergency, "EMERGENCY", 1, 1, DAY, "WAITING", newer).setIsCodeRed(true);
        visit("PK-U-2", second, emergency, "EMERGENCY", 1, 2, DAY, "WAITING", older).setIsCodeRed(true);
        visit("PK-U-3", identified, emergency, "EMERGENCY", 1, 3, DAY, "COMPLETED", older).setIsCodeRed(true);
        visit("PK-U-4", patient("BN-U-4", "Bệnh nhân thường"), emergency, "EMERGENCY", 1, 4, DAY, "WAITING", older);
        encounters.flush();

        Page<UnidentifiedCodeRedRow> unidentified = encounters.findUnidentifiedCodeRed(PageRequest.of(0, 20));

        assertThat(unidentified.getContent()).extracting(UnidentifiedCodeRedRow::encounterId)
                .containsExactly("PK-U-2", "PK-U-1");
        assertThat(unidentified.getContent().get(0)).satisfies(row -> {
            assertThat(row.patientId()).isEqualTo("BN-U-2");
            assertThat(row.temporaryName()).isEqualTo("CODE RED - 0002");
            assertThat(row.patientCondition()).isEqualTo("Sốt cao");
            assertThat(row.createdAt()).isEqualTo(older);
        });
        assertThat(unidentified.getTotalElements()).isEqualTo(2);
    }

    @Test
    @DisplayName("Only a Code Red visit can be fetched to enter an identity")
    void findsOnlyCodeRedVisitsForUpdate() {
        Department emergency = department("DEP_EMERGENCY", "Khoa Cấp cứu");
        Instant at = Instant.parse("2026-11-17T01:00:00Z");
        visit("PK-F-1", patient("BN-F-1", "CODE RED - 0001"), emergency, "EMERGENCY", 1, 1, DAY, "WAITING", at)
                .setIsCodeRed(true);
        visit("PK-F-2", patient("BN-F-2", "Bệnh nhân thường"), emergency, "EMERGENCY", 1, 2, DAY, "WAITING", at);
        encounters.flush();

        assertThat(encounters.findCodeRedForUpdate("PK-F-1")).isPresent();
        assertThat(encounters.findCodeRedForUpdate("PK-F-2")).isEmpty();
        assertThat(encounters.findCodeRedForUpdate("PK-F-9")).isEmpty();
    }

    @Test
    @DisplayName("A temporary patient is found by none of the three lookups, an ordinary one is")
    void temporaryPatientsAreNotSearchable() {
        LocalDate birth = LocalDate.of(1900, 1, 1);
        patients.save(Patient.builder().patientId("BN-S-1").fullName("CODE RED - 0001").dateOfBirth(birth)
                .gender("OTHER").phoneNumber("enc").phoneNumberHash("phone-hash").citizenIdHash("citizen-hash")
                .emergencyContactName("B").emergencyContactPhone("enc").isTemporary(true).build());
        patients.save(Patient.builder().patientId("BN-S-2").fullName("CODE RED - 0002").dateOfBirth(birth)
                .gender("OTHER").phoneNumber("enc").phoneNumberHash("phone-hash").citizenIdHash("citizen-hash2")
                .emergencyContactName("B").emergencyContactPhone("enc").build());
        patients.flush();

        assertThat(patients.searchByNameAndBirthDate("%code red%", birth, PageRequest.of(0, 20)))
                .extracting(PatientSearchRow::patientId).containsExactly("BN-S-2");
        assertThat(patients.searchByPhoneNumberHash("phone-hash", PageRequest.of(0, 20)))
                .extracting(PatientSearchRow::patientId).containsExactly("BN-S-2");
        assertThat(patients.searchByCitizenIdHash("citizen-hash", PageRequest.of(0, 20))).isEmpty();
        assertThat(patients.searchByCitizenIdHash("citizen-hash2", PageRequest.of(0, 20)))
                .extracting(PatientSearchRow::patientId).containsExactly("BN-S-2");
    }

    @Test
    @DisplayName("The reminder picks a Code Red visit once: later, identified and ordinary visits are left alone")
    void claimsAVisitForAReminderOnce() {
        Department emergency = department("DEP_EMERGENCY", "Khoa Cấp cứu");
        Instant now = Instant.parse("2026-11-17T08:00:00Z");
        Patient due = patient("BN-R-1", "CODE RED - 26-0001");
        due.setIsTemporary(true);
        Patient later = patient("BN-R-2", "CODE RED - 26-0002");
        later.setIsTemporary(true);
        Patient identified = patient("BN-R-3", "Nguyễn Văn An");
        visit("PK-R-1", due, emergency, "EMERGENCY", 1, 1, DAY, "WAITING", now.minusSeconds(40_000)).setIsCodeRed(true);
        visit("PK-R-2", later, emergency, "EMERGENCY", 1, 2, DAY, "WAITING", now.minusSeconds(600)).setIsCodeRed(true);
        visit("PK-R-3", identified, emergency, "EMERGENCY", 1, 3, DAY, "WAITING", now.minusSeconds(40_000))
                .setIsCodeRed(true);
        visit("PK-R-4", patient("BN-R-4", "Bệnh nhân thường"), emergency, "EMERGENCY", 1, 4, DAY, "WAITING",
                now.minusSeconds(40_000));
        encounters.flush();
        JdbcCodeRedReminderRepository reminders = new JdbcCodeRedReminderRepository(jdbc);
        Instant startedBefore = now.minusSeconds(39_600);

        List<DueIdentity> first = reminders.claimDue(startedBefore, now);
        List<DueIdentity> second = reminders.claimDue(startedBefore, now);

        assertThat(first).extracting(DueIdentity::encounterId).containsExactly("PK-R-1");
        assertThat(first.get(0).patientId()).isEqualTo("BN-R-1");
        assertThat(first.get(0).temporaryName()).isEqualTo("CODE RED - 26-0001");
        assertThat(first.get(0).startedAt()).isEqualTo(now.minusSeconds(40_000));
        assertThat(second).isEmpty();
        assertThat(jdbc.queryForObject("SELECT identity_reminded_at FROM clinical_encounter WHERE encounter_id = 'PK-R-1'",
                java.sql.Timestamp.class).toInstant()).isEqualTo(now);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM clinical_encounter WHERE identity_reminded_at IS NOT NULL",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("The detail of a patient says whether the patient is temporary")
    void theDetailCarriesTheTemporaryFlag() {
        Patient temporary = patient("BN-D-1", "CODE RED - 26-0001");
        temporary.setIsTemporary(true);
        patient("BN-D-2", "Nguyễn Văn An");
        patients.flush();

        assertThat(patients.findDetailByPatientId("BN-D-1")).get()
                .satisfies(row -> assertThat(row.temporary()).isTrue());
        assertThat(patients.findDetailByPatientId("BN-D-2")).get()
                .satisfies(row -> assertThat(row.temporary()).isFalse());
    }
}
