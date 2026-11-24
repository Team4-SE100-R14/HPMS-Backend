package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ParaclinicalOrderDetailRepository extends JpaRepository<ParaclinicalOrderDetail, String> {

    /** The service lines of an order, in the order they were requested, with their catalog entry. */
    @Query("select d from ParaclinicalOrderDetail d join fetch d.service left join fetch d.technician "
            + "where d.order.orderId = :orderId order by d.detailId")
    List<ParaclinicalOrderDetail> findByOrderId(@Param("orderId") String orderId);

    /**
     * The technician worklist: service lines of the given kind (any kind when {@code type} is null) in one of the
     * statuses, oldest order first, with the patient and the ordering doctor so a page costs one query. The casts
     * give PostgreSQL a type for a parameter that is null.
     */
    @Query(value = "select d from ParaclinicalOrderDetail d join fetch d.service join fetch d.order o "
            + "join fetch o.encounter e join fetch e.patient left join fetch o.orderedBy left join fetch d.technician "
            + "where (cast(:type as string) is null or d.serviceType = :type) and d.detailStatus in :statuses "
            + "order by o.orderDateTime, d.detailId",
            countQuery = "select count(d) from ParaclinicalOrderDetail d "
                    + "where (cast(:type as string) is null or d.serviceType = :type) and d.detailStatus in :statuses")
    Page<ParaclinicalOrderDetail> findWorklist(@Param("type") String type,
                                               @Param("statuses") Collection<String> statuses, Pageable pageable);

    /** Just the statuses of an order's service lines, to work out the status of the order. */
    @Query("select d.detailStatus from ParaclinicalOrderDetail d where d.order.orderId = :orderId")
    List<String> findStatusesByOrderId(@Param("orderId") String orderId);

    /** The service lines of all orders of an encounter in the given status, in the order they were completed. */
    @Query("select d from ParaclinicalOrderDetail d join fetch d.service "
            + "where d.order.encounter.encounterId = :encounterId and d.detailStatus = :status "
            + "order by d.completedTime, d.detailId")
    List<ParaclinicalOrderDetail> findByEncounterIdAndStatus(@Param("encounterId") String encounterId,
                                                             @Param("status") String status);
}
