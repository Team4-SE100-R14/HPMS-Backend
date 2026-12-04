package com.hpms.repository.monitoring;

import com.hpms.entity.monitoring.MedicalAlertParameter;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface MedicalAlertParameterRepository extends JpaRepository<MedicalAlertParameter, String> {

    List<MedicalAlertParameter> findByAlertAlertIdInOrderByParameterName(Collection<String> alertIds);

    /**
     * When the parameter last raised an alert at one of the levels, if that was after {@code since}. This is the
     * fallback of the cooldown when Redis cannot be reached: the alerts themselves are the record of what was sent.
     * An alert whose sheet was voided is left out, as voiding the sheet ends the cooldown it started.
     */
    @Query("select max(a.detectedTime) from MedicalAlertParameter p join p.alert a "
            + "where a.inpatientRecord.inpatientId = :inpatientId and p.parameterName = :parameter "
            + "and p.thresholdLevel in :levels and a.detectedTime > :since and a.vitalsRecord.voidedAt is null")
    Instant lastAlertedSince(@Param("inpatientId") String inpatientId, @Param("parameter") String parameter,
                             @Param("levels") Collection<String> levels, @Param("since") Instant since);

    /** Ids of the alerts that named the parameter for the inpatient, newest first (voided sheets included). */
    @Query("select a.alertId from MedicalAlertParameter p join p.alert a "
            + "where a.inpatientRecord.inpatientId = :inpatientId and p.parameterName = :parameter "
            + "order by a.detectedTime desc, a.alertId desc")
    List<String> latestAlertIds(@Param("inpatientId") String inpatientId, @Param("parameter") String parameter,
                                Pageable pageable);
}
