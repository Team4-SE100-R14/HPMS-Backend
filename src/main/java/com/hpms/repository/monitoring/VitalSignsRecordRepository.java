package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.VitalSignsRecord;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface VitalSignsRecordRepository extends JpaRepository<VitalSignsRecord, String> {

    /** Newest valid (not voided) sheets of an inpatient first; page size gives the "last N". */
    @Query("select v from VitalSignsRecord v where v.inpatientRecord.inpatientId = :inpatientId "
            + "and v.voidedAt is null order by v.recordedDateTime desc, v.createdAt desc")
    List<VitalSignsRecord> findValidByInpatient(@Param("inpatientId") String inpatientId, Pageable pageable);

    /** Whether a valid sheet of the inpatient was measured after {@code measuredAt}: then a sheet at that time is a back-fill. */
    @Query("select count(v) > 0 from VitalSignsRecord v where v.inpatientRecord.inpatientId = :inpatientId "
            + "and v.voidedAt is null and v.vitalsId <> :vitalsId and v.recordedDateTime > :measuredAt")
    boolean existsValidMeasuredAfter(@Param("inpatientId") String inpatientId, @Param("vitalsId") String vitalsId,
                                     @Param("measuredAt") java.time.Instant measuredAt);
}
