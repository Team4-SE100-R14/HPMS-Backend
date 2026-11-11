package com.hpms.repository.patient;

import com.hpms.entity.patient.HealthRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HealthRecordRepository extends JpaRepository<HealthRecord, String> {
}
