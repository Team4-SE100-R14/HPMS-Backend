package com.hpms.repository.prescription;

import com.hpms.entity.prescription.DrugInteraction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * Drug interaction reference matrix repository (UC-PRES-04.4).
 * Serves as the primary low-latency cache before reaching out to external clinical APIs.
 */
public interface DrugInteractionRepository extends JpaRepository<DrugInteraction, String> {

    /**
     * Looks up an interaction record matching the two active ingredients bidirectionally (A + B or B + A).
     */
    @Query("select d from DrugInteraction d where "
            + "(lower(d.ingredientA) = lower(:ingredientA) and lower(d.ingredientB) = lower(:ingredientB)) or "
            + "(lower(d.ingredientA) = lower(:ingredientB) and lower(d.ingredientB) = lower(:ingredientA))")
    Optional<DrugInteraction> findByPair(@Param("ingredientA") String ingredientA,
                                         @Param("ingredientB") String ingredientB);
}
