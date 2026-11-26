package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.MedicalAlertParameter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;

public interface MedicalAlertParameterRepository extends JpaRepository<MedicalAlertParameter, String> {

    java.util.List<MedicalAlertParameter> findByAlertAlertIdInOrderByParameterName(Collection<String> alertIds);

    /**
     * When the parameter last raised an alert at one of the levels, if that was after {@code since}. This is the
     * fallback of the cooldown when Redis cannot be reached: the alerts themselves are the record of what was sent.
     */
    @Query("select max(a.detectedTime) from MedicalAlertParameter p join p.alert a "
            + "where a.inpatientRecord.inpatientId = :inpatientId and p.parameterName = :parameter "
            + "and p.thresholdLevel in :levels and a.detectedTime > :since")
    Instant lastAlertedSince(@Param("inpatientId") String inpatientId, @Param("parameter") String parameter,
                             @Param("levels") Collection<String> levels, @Param("since") Instant since);
}
