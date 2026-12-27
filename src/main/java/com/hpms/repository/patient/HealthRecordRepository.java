package com.hpms.repository.patient;

import com.hpms.entity.patient.HealthRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface HealthRecordRepository extends JpaRepository<HealthRecord, String> {

    /** The one lifetime health record of a patient; empty when the patient has none. */
    Optional<HealthRecord> findByPatient_PatientId(String patientId);

    /** Locks the patient's lifetime health record row for concurrent state transitions (e.g. permanent lock). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select hr from HealthRecord hr where hr.patient.patientId = :patientId")
    Optional<HealthRecord> findByPatientIdForUpdate(@Param("patientId") String patientId);

    /** Batch lookup for admin patient lists to avoid per-row queries. */
    List<HealthRecord> findByPatient_PatientIdIn(Collection<String> patientIds);
}
