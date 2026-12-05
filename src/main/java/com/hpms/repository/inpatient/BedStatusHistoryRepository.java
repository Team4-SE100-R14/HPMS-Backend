package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.BedStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BedStatusHistoryRepository extends JpaRepository<BedStatusHistory, String> {
}
