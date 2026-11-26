package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.VitalParameterResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface VitalParameterResultRepository extends JpaRepository<VitalParameterResult, String> {

    boolean existsByVitalsRecordVitalsId(String vitalsId);

    List<VitalParameterResult> findByVitalsRecordVitalsId(String vitalsId);

    /**
     * Whether the parameter was back to normal in a sheet evaluated after {@code since} (cooldown fallback). A voided
     * sheet proves nothing, so its results do not count.
     */
    @Query("select count(r) > 0 from VitalParameterResult r where r.inpatientId = :inpatientId "
            + "and r.parameterName = :parameter and r.thresholdLevel = :level and r.evaluatedAt > :since "
            + "and r.vitalsRecord.voidedAt is null")
    boolean existsLiveResultAfter(@Param("inpatientId") String inpatientId, @Param("parameter") String parameter,
                                  @Param("level") String level, @Param("since") Instant since);
}
