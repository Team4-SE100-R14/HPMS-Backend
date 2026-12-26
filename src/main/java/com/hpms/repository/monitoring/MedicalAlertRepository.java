package com.hpms.repository.monitoring;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.monitoring.MedicalAlert;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MedicalAlertRepository extends JpaRepository<MedicalAlert, String> {

    String WITH_PATIENT = "select a from MedicalAlert a join fetch a.vitalsRecord v join fetch a.inpatientRecord i "
            + "join fetch i.healthRecord h "
            + "join fetch h.patient p join fetch a.department d ";

    /** The alerts of the wards in a status, critical (RED) first then newest first, with the patient they are about. */
    @Query(WITH_PATIENT + "where d.departmentCode in :wards and a.processingStatus = :status "
            + "order by case when a.severity = 'RED' then 0 else 1 end, a.detectedTime desc, a.alertId desc")
    List<MedicalAlert> findByWardsAndStatus(@Param("wards") Collection<String> wards,
                                            @Param("status") String status, Pageable pageable);

    @Query(WITH_PATIENT + "where a.alertId = :alertId")
    Optional<MedicalAlert> findDetailById(@Param("alertId") String alertId);

    /**
     * Takes the alert over only if nobody has: one statement, so of two nurses who press at the same moment exactly
     * one changes a row. Returns 1 for the one who won, 0 for everyone else.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update MedicalAlert a set a.processingStatus = 'ACKNOWLEDGED', a.handledByStaff = :staff, "
            + "a.acknowledgedAt = :now, a.updatedAt = :now where a.alertId = :alertId "
            + "and a.processingStatus = 'TRIGGERED'")
    int acknowledgeIfTriggered(@Param("alertId") String alertId, @Param("staff") MedicalStaff staff,
                               @Param("now") Instant now);

    List<MedicalAlert> findByVitalsRecordVitalsId(String vitalsId);

    @Query("select max(a.eventSequence) from MedicalAlert a")
    Long maxEventSequence();

    @Query("select a.detectedTime from MedicalAlert a where a.eventSequence = :sequence")
    Optional<Instant> findDetectedTimeByEventSequence(@Param("sequence") long sequence);

    @Transactional
    @Modifying
    @Query("update MedicalAlert a set a.eventSequence = :sequence where a.alertId = :alertId")
    int assignEventSequence(@Param("alertId") String alertId, @Param("sequence") long sequence);
}
