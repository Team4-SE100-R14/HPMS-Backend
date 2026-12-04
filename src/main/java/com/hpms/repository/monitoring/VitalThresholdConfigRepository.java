package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.VitalThresholdConfig;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VitalThresholdConfigRepository extends JpaRepository<VitalThresholdConfig, String> {
}
