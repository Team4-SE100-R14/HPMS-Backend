package com.hpms.integration.encounter;

import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.PatientEncounterRow;
import com.hpms.service.encounter.EncounterAutoLockService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/** The auto-lock of overdue visits against a real PostgreSQL, with its state triggers and row locks. */
class EncounterAutoLockIntegrationTest extends AbstractIntegrationTest {

    private static final Duration OVERDUE = Duration.ofHours(24).plusMinutes(1);
    private static final Duration RECENT = Duration.ofHours(24).minusMinutes(5);

    @Autowired private EncounterAutoLockService autoLockService;
    @Autowired private ClinicalEncounterRepository encounterRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    private TransactionTemplate transaction;

    @BeforeEach
    void setUpTransaction() {
        transaction = new TransactionTemplate(transactionManager);
    }

    /** A visit of a new patient, received that long ago. */
    private void encounter(String encounterId, String status, Duration receivedAgo) {
        transaction.executeWithoutResult(ignored -> {
            Patient patient = Patient.builder().patientId("BN-" + encounterId).fullName("Nguyễn Văn An")
                    .dateOfBirth(LocalDate.of(1985, 8, 15)).gender("MALE").phoneNumber("phone-" + encounterId)
                    .address("12 Nguyễn Trãi").emergencyContactName("Nguyễn Thị Lan")
                    .emergencyContactPhone("contact-" + encounterId).build();
            entityManager.persist(patient);
            HealthRecord record = HealthRecord.builder().recordId("HS-" + encounterId).patient(patient).build();
            entityManager.persist(record);
            entityManager.persist(ClinicalEncounter.builder().encounterId(encounterId).patient(patient)
                    .healthRecord(record).chiefComplaint("Sốt cao").status(status)
                    .examDateTime(Instant.now().minus(receivedAgo)).build());
        });
    }

    private void draft(String prescriptionId, String encounterId) {
        jdbc.update("INSERT INTO user_account (user_id, username, password_hash, role, is_active) "
                + "VALUES ('usr-1', 'bacsi1', 'not-used', 'DOCTOR', TRUE) ON CONFLICT DO NOTHING");
        jdbc.update("INSERT INTO medical_staff (staff_id, account_id, full_name, date_of_birth, gender, phone_number, "
                + "address, role) VALUES ('NV-1', 'usr-1', 'Trần Bình', '1980-01-01', 'MALE', 'staff-1', "
                + "'1 Lê Lợi', 'DOCTOR') ON CONFLICT DO NOTHING");
        jdbc.update("INSERT INTO prescription (prescription_id, prescription_code, encounter_id, doctor_id, status) "
                + "VALUES (?, ?, ?, 'NV-1', 'DRAFT')", prescriptionId, prescriptionId, encounterId);
    }

    private String prescriptionStatus(String prescriptionId) {
        return jdbc.queryForObject("SELECT status FROM prescription WHERE prescription_id = ?", String.class,
                prescriptionId);
    }

    private int systemAudits(String action, String targetId) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = ? "
                + "AND target_id = ? AND actor_id IS NULL AND change_diff ->> 'actor' = 'SYSTEM_DAEMON'",
                Integer.class, action, targetId);
        return count == null ? 0 : count;
    }

    @Test
    @DisplayName("Visits open for 24 hours are locked whatever their status, with no signature; a recent one is not")
    void locksOverdueVisits() {
        encounter("PK-1", "WAITING", OVERDUE);
        encounter("PK-2", "IN_PROGRESS", OVERDUE);
        encounter("PK-3", "AWAITING_LAB", OVERDUE);
        encounter("PK-4", "IN_PROGRESS", RECENT);

        assertThat(autoLockService.lockOverdueEncounters()).isEqualTo(3);

        for (String encounterId : new String[]{"PK-1", "PK-2", "PK-3"}) {
            ClinicalEncounter locked = encounterRepository.findById(encounterId).orElseThrow();
            assertThat(locked.getStatus()).isEqualTo("COMPLETED");
            assertThat(locked.getIsLocked()).isTrue();
            assertThat(locked.getLockedAt()).isNotNull();
            assertThat(locked.getLockedBy()).isNull();
            assertThat(locked.getClosureNote()).isEqualTo("AUTO_LOCKED_24H_INACTIVITY");
            assertThat(systemAudits("AUTO_LOCK", encounterId)).isEqualTo(1);
        }
        assertThat(encounterRepository.findPatientEncounters("BN-PK-1", "COMPLETED", PageRequest.of(0, 10)))
                .singleElement().extracting(PatientEncounterRow::closureNote).isEqualTo("AUTO_LOCKED_24H_INACTIVITY");
        assertThat(encounterRepository.findById("PK-4").orElseThrow().getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(autoLockService.lockOverdueEncounters()).isZero();
    }

    @Test
    @DisplayName("The draft of a locked visit is cancelled, while a locked prescription and a recent draft stay")
    void cancelsTheDraft() {
        encounter("PK-1", "IN_PROGRESS", OVERDUE);
        encounter("PK-2", "IN_PROGRESS", OVERDUE);
        encounter("PK-3", "IN_PROGRESS", RECENT);
        draft("DT-1", "PK-1");
        draft("DT-2", "PK-2");
        jdbc.update("INSERT INTO medication_safety_check (check_id, prescription_id, doctor_id, "
                + "evaluation_date_time, system_decision) VALUES ('KT-2', 'DT-2', 'NV-1', "
                + "now() + interval '1 minute', 'ALLOW')");
        jdbc.update("UPDATE prescription SET status = 'LOCKED' WHERE prescription_id = 'DT-2'");
        draft("DT-3", "PK-3");

        assertThat(autoLockService.lockOverdueEncounters()).isEqualTo(2);

        assertThat(prescriptionStatus("DT-1")).isEqualTo("CANCELLED");
        assertThat(prescriptionStatus("DT-2")).isEqualTo("LOCKED");
        assertThat(prescriptionStatus("DT-3")).isEqualTo("DRAFT");
        assertThat(systemAudits("CANCEL", "DT-1")).isEqualTo(1);
    }

    @Test
    @DisplayName("A visit a doctor is saving right now is passed by without waiting, and locked at the next run")
    void passesByABusyVisit() {
        encounter("PK-1", "IN_PROGRESS", OVERDUE);

        Integer lockedWhileBusy = transaction.execute(ignored -> {
            encounterRepository.findByIdForUpdate("PK-1").orElseThrow();
            return CompletableFuture.supplyAsync(autoLockService::lockOverdueEncounters).join();
        });

        assertThat(lockedWhileBusy).isZero();
        assertThat(autoLockService.lockOverdueEncounters()).isEqualTo(1);
    }
}
