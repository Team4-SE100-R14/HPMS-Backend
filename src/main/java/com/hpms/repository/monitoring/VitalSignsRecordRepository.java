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
}
