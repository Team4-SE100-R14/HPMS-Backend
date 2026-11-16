package com.hpms.repository.prescription;

import com.hpms.entity.prescription.Prescription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;

public interface PrescriptionRepository extends JpaRepository<Prescription, String> {

    /**
     * Cancels the prescriptions of these visits that are still drafts; prescriptions that were locked stay as they
     * are. The pending changes are written first and the persistence context is cleared afterwards, because the
     * statement changes rows behind the entities it holds.
     *
     * @return how many drafts were cancelled
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Prescription p set p.status = :cancelled, p.updatedAt = :now "
            + "where p.encounter.encounterId in :encounterIds and p.status = :draft")
    int cancelDrafts(@Param("encounterIds") Collection<String> encounterIds, @Param("draft") String draft,
                     @Param("cancelled") String cancelled, @Param("now") Instant now);
}
