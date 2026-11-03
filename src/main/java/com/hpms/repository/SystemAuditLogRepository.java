package com.hpms.repository;

import com.hpms.entity.analytics.SystemAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SystemAuditLogRepository extends JpaRepository<SystemAuditLog, String> {
}
