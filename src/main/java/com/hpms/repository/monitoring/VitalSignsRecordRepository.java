package com.hpms.repository.monitoring;

import java.time.Instant;
import com.hpms.entity.monitoring.VitalSignsRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VitalSignsRecordRepository extends JpaRepository<VitalSignsRecord, String> {

    /** Newest valid (not voided) sheets of an inpatient first; page size gives the "last N". */
    @Query("select v from VitalSignsRecord v where v.inpatientRecord.inpatientId = :inpatientId "
            + "and v.voidedAt is null order by v.recordedDateTime desc, v.createdAt desc")
    List<VitalSignsRecord> findValidByInpatient(@Param("inpatientId") String inpatientId, Pageable pageable);

    /** The sheets of an inpatient, newest first; voided ones only when asked for. */
    @Query(value = "select v from VitalSignsRecord v where v.inpatientRecord.inpatientId = :inpatientId "
            + "and (:includeVoided = true or v.voidedAt is null) "
            + "order by v.recordedDateTime desc, v.createdAt desc",
            countQuery = "select count(v) from VitalSignsRecord v where v.inpatientRecord.inpatientId = :inpatientId "
                    + "and (:includeVoided = true or v.voidedAt is null)")
    Page<VitalSignsRecord> findHistory(@Param("inpatientId") String inpatientId,
                                       @Param("includeVoided") boolean includeVoided, Pageable pageable);

    /** Whether a valid sheet of the inpatient was measured after {@code measuredAt}: then a sheet at that time is a back-fill. */
    @Query("select count(v) > 0 from VitalSignsRecord v where v.inpatientRecord.inpatientId = :inpatientId "
            + "and v.voidedAt is null and v.vitalsId <> :vitalsId and v.recordedDateTime > :measuredAt")
    boolean existsValidMeasuredAfter(@Param("inpatientId") String inpatientId, @Param("vitalsId") String vitalsId,
                                     @Param("measuredAt") Instant measuredAt);

    /** Loads a sheet and locks its row until the transaction ends, so two voids of it cannot both succeed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from VitalSignsRecord v where v.vitalsId = :vitalsId")
    Optional<VitalSignsRecord> findByIdForUpdate(@Param("vitalsId") String vitalsId);
}
