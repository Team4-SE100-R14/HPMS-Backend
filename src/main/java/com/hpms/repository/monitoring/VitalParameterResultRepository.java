package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.VitalParameterResult;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VitalParameterResultRepository extends JpaRepository<VitalParameterResult, String> {

    boolean existsByVitalsRecordVitalsId(String vitalsId);

    /** Whether the parameter was back to normal in a sheet evaluated after {@code since} (cooldown fallback). */
    boolean existsByInpatientIdAndParameterNameAndThresholdLevelAndEvaluatedAtAfter(
            String inpatientId, String parameterName, String thresholdLevel, java.time.Instant since);
}
