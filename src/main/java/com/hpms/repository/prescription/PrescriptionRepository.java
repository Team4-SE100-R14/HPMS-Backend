package com.hpms.repository.prescription;

import com.hpms.entity.prescription.Prescription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PrescriptionRepository extends JpaRepository<Prescription, String> {

    /** Whether the encounter still has a prescription in this status (for example one still being edited). */
    @Query("select count(p) > 0 from Prescription p "
            + "where p.encounter.encounterId = :encounterId and p.status = :status")
    boolean existsByEncounterAndStatus(@Param("encounterId") String encounterId, @Param("status") String status);
}
