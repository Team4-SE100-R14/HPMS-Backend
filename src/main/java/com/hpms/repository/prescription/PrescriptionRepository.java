package com.hpms.repository.prescription;

import com.hpms.entity.prescription.Prescription;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PrescriptionRepository extends JpaRepository<Prescription, String> {

    /** Whether the encounter still has a prescription in this status (for example one still being edited). */
    @Query("select count(p) > 0 from Prescription p "
            + "where p.encounter.encounterId = :encounterId and p.status = :status")
    boolean existsByEncounterAndStatus(@Param("encounterId") String encounterId, @Param("status") String status);

    /**
     * The prescriptions of the encounter that stand: those in the given status that no later prescription in that
     * status has replaced, in the order they were written.
     */
    @Query("select p from Prescription p where p.encounter.encounterId = :encounterId and p.status = :status "
            + "and not exists (select c.prescriptionId from Prescription c "
            + "where c.parentPrescription = p and c.status = :status) "
            + "order by p.prescribedDateTime, p.prescriptionId")
    List<Prescription> findStandingByEncounterId(@Param("encounterId") String encounterId,
                                                @Param("status") String status);

    /** The draft of an encounter: the database allows at most one at a time. */
    Optional<Prescription> findByEncounter_EncounterIdAndStatus(String encounterId, String status);

    /** The prescription an earlier request with this key created on the encounter. */
    Optional<Prescription> findByEncounter_EncounterIdAndIdempotencyKey(String encounterId, String idempotencyKey);

    /** Whether the parent prescription already has an active (non-cancelled) replacement. */
    boolean existsByParentPrescription_PrescriptionIdAndStatusNot(String parentPrescriptionId, String status);

    /**
     * Marks the prescription the encounter still has in this status as changed, so that a safety check made before
     * {@code changedAt} no longer counts and has to be run again. Written as one statement so that it cannot undo a
     * lock that happens at the same time.
     */
    @Modifying(flushAutomatically = true)
    @Query("update Prescription p set p.updatedAt = :changedAt "
            + "where p.encounter.encounterId = :encounterId and p.status = :status")
    int markChanged(@Param("encounterId") String encounterId, @Param("status") String status,
                    @Param("changedAt") Instant changedAt);

    /** Loads the prescription and locks its row until the transaction ends, so two saves of one draft run in turn. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Prescription p where p.prescriptionId = :prescriptionId")
    Optional<Prescription> findByIdForUpdate(@Param("prescriptionId") String prescriptionId);
}
