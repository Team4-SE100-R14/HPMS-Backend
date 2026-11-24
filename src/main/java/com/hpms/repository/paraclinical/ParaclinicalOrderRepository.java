package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ParaclinicalOrderRepository extends JpaRepository<ParaclinicalOrder, String> {

    /** Whether the encounter has an order that has not got all its results yet. */
    @Query("select count(o) > 0 from ParaclinicalOrder o "
            + "where o.encounter.encounterId = :encounterId and o.overallStatus <> 'COMPLETED'")
    boolean existsUnfinishedByEncounterId(@Param("encounterId") String encounterId);

    /** All orders of the encounter, oldest first, with the doctor who issued each. */
    @Query("select o from ParaclinicalOrder o left join fetch o.orderedBy "
            + "where o.encounter.encounterId = :encounterId order by o.orderDateTime, o.orderId")
    List<ParaclinicalOrder> findAllByEncounterId(@Param("encounterId") String encounterId);

    /** The order of the encounter whose results the doctor has not confirmed reading yet; at most one exists. */
    @Query("select o from ParaclinicalOrder o left join fetch o.orderedBy "
            + "where o.encounter.encounterId = :encounterId and o.acknowledgedAt is null")
    Optional<ParaclinicalOrder> findOpenByEncounterId(@Param("encounterId") String encounterId);

    /** The order created by the request that carried this idempotency key, if any. */
    @Query("select o from ParaclinicalOrder o left join fetch o.orderedBy "
            + "where o.encounter.encounterId = :encounterId and o.idempotencyKey = :key")
    Optional<ParaclinicalOrder> findByEncounterIdAndIdempotencyKey(@Param("encounterId") String encounterId,
                                                                   @Param("key") String key);

    /**
     * Loads the order and locks its row until the transaction ends. Everything that changes one of its service
     * lines goes through this lock, so two technicians finishing the last two lines at the same moment cannot
     * both miss that the order is now complete.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ParaclinicalOrder o where o.orderId = :orderId")
    Optional<ParaclinicalOrder> findByIdForUpdate(@Param("orderId") String orderId);

    /**
     * Same lock as {@link #findByIdForUpdate}, found from one of the order's service lines. Also eagerly fetches
     * {@code orderedBy} and its {@code account} so that {@code announceCompletion} can read the doctor's user-id
     * without extra round trips when the last result arrives.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ParaclinicalOrder o "
            + "left join fetch o.orderedBy ob left join fetch ob.account "
            + "where o.orderId = (select d.order.orderId from ParaclinicalOrderDetail d where d.detailId = :detailId)")
    Optional<ParaclinicalOrder> findByDetailIdForUpdate(@Param("detailId") String detailId);
}
