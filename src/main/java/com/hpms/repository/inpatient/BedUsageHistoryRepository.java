package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.BedUsageHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BedUsageHistoryRepository extends JpaRepository<BedUsageHistory, String> {

    /** The stay of the patient that has not ended yet; a patient lies in one bed at a time. */
    @Query("select u from BedUsageHistory u where u.inpatientRecord.inpatientId = :inpatientId and u.endTime is null")
    Optional<BedUsageHistory> findOpenByInpatient(@Param("inpatientId") String inpatientId);
}
