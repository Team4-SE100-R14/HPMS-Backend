package com.hpms.repository.consultation;

import com.hpms.entity.consultation.ClinicalAddendum;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ClinicalAddendumRepository extends JpaRepository<ClinicalAddendum, String> {

    /** Addenda of an encounter, oldest first; the author is fetched with them so listing does not query per row. */
    @EntityGraph(attributePaths = "createdByDoctor")
    @Query("select a from ClinicalAddendum a where a.encounter.encounterId = :encounterId "
            + "order by a.createdAt asc, a.addendumId asc")
    List<ClinicalAddendum> findByEncounterOrdered(@Param("encounterId") String encounterId);
}
