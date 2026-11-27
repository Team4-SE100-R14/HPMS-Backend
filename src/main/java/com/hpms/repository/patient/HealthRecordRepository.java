package com.hpms.repository.patient;

import com.hpms.entity.patient.HealthRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface HealthRecordRepository extends JpaRepository<HealthRecord, String> {

    /** The one lifetime health record of a patient; empty when the patient has none. */
    Optional<HealthRecord> findByPatient_PatientId(String patientId);
}
