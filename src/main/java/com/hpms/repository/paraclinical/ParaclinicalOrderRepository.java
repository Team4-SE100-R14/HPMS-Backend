package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ParaclinicalOrderRepository extends JpaRepository<ParaclinicalOrder, String> {

    /** Overall status of the encounter's paraclinical order; empty when the encounter has none (at most one). */
    @Query("select o.overallStatus from ParaclinicalOrder o where o.encounter.encounterId = :encounterId")
    Optional<String> findOverallStatusByEncounterId(@Param("encounterId") String encounterId);
}
