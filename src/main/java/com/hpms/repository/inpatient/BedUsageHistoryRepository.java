package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.BedUsageHistory;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BedUsageHistoryRepository extends JpaRepository<BedUsageHistory, String> {

    /** The same stay, locked {@code FOR UPDATE} until the transaction ends, to end it in a change of bed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from BedUsageHistory u where u.inpatientRecord.inpatientId = :inpatientId and u.endTime is null")
    Optional<BedUsageHistory> findOpenByInpatientForUpdate(@Param("inpatientId") String inpatientId);

    /** The stay of the patient that has not ended yet; a patient lies in one bed at a time. */
    @Query("select u from BedUsageHistory u where u.inpatientRecord.inpatientId = :inpatientId and u.endTime is null")
    Optional<BedUsageHistory> findOpenByInpatient(@Param("inpatientId") String inpatientId);

    /** Whether some stay of the patient ended with the given release reason. */
    @Query("select count(u) > 0 from BedUsageHistory u where u.inpatientRecord.inpatientId = :inpatientId "
            + "and u.releaseReason = :releaseReason")
    boolean existsTransferEndedByInpatient(@Param("inpatientId") String inpatientId,
                                           @Param("releaseReason") String releaseReason);

    /** Whether a stay of the patient in the given source bed ended with the given release reason. */
    @Query("select count(u) > 0 from BedUsageHistory u where u.inpatientRecord.inpatientId = :inpatientId "
            + "and u.bed.bedId = :bedId and u.releaseReason = :releaseReason")
    boolean existsTransferEndedFromBed(@Param("inpatientId") String inpatientId,
                                       @Param("bedId") String bedId,
                                       @Param("releaseReason") String releaseReason);

    /** Whether somebody still lies in the bed. */
    @Query("select count(u) > 0 from BedUsageHistory u where u.bed.bedId = :bedId and u.endTime is null")
    boolean existsOpenByBed(@Param("bedId") String bedId);
}
