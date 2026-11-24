package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.MedicalAlert;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MedicalAlertRepository extends JpaRepository<MedicalAlert, String> {
}
