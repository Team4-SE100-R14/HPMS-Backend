package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ParaclinicalOrderRepository extends JpaRepository<ParaclinicalOrder, String> {

    /** Overall status of the encounter's paraclinical order; empty when the encounter has none (at most one). */
    @Query("select o.overallStatus from ParaclinicalOrder o where o.encounter.encounterId = :encounterId")
    Optional<String> findOverallStatusByEncounterId(@Param("encounterId") String encounterId);

    /** The encounter's order with the doctor who issued it; empty when the encounter has none (at most one). */
    @Query("select o from ParaclinicalOrder o left join fetch o.orderedBy where o.encounter.encounterId = :encounterId")
    Optional<ParaclinicalOrder> findByEncounterId(@Param("encounterId") String encounterId);

    boolean existsByEncounterEncounterId(String encounterId);

    /** Same lock as {@link #findByIdForUpdate}, found from one of the order's service lines. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ParaclinicalOrder o where o.orderId = "
            + "(select d.order.orderId from ParaclinicalOrderDetail d where d.detailId = :detailId)")
    Optional<ParaclinicalOrder> findByDetailIdForUpdate(@Param("detailId") String detailId);

    /**
     * Loads the order and locks its row until the transaction ends. Everything that changes one of its service
     * lines goes through this lock, so two technicians finishing the last two lines at the same moment cannot
     * both miss that the order is now complete.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ParaclinicalOrder o where o.orderId = :orderId")
    Optional<ParaclinicalOrder> findByIdForUpdate(@Param("orderId") String orderId);
}
