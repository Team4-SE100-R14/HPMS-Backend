package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.MonitoringSetting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MonitoringSettingRepository extends JpaRepository<MonitoringSetting, String> {
}
