package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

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

    /**
     * Service lines handled by a specific technician (most recently completed/updated first), used for the
     * technician's personal work history view.
     */
    @Query(value = "select d from ParaclinicalOrderDetail d join fetch d.service join fetch d.order o "
            + "join fetch o.encounter e join fetch e.patient left join fetch o.orderedBy left join fetch d.technician t "
            + "where t.staffId = :technicianId "
            + "and (cast(:type as string) is null or d.serviceType = :type) and d.detailStatus in :statuses "
            + "order by coalesce(d.completedTime, d.startedTime, o.orderDateTime) desc, d.detailId desc",
            countQuery = "select count(d) from ParaclinicalOrderDetail d "
                    + "where d.technician.staffId = :technicianId "
                    + "and (cast(:type as string) is null or d.serviceType = :type) and d.detailStatus in :statuses")
    Page<ParaclinicalOrderDetail> findTechnicianHistory(@Param("technicianId") String technicianId,
                                                        @Param("type") String type,
                                                        @Param("statuses") Collection<String> statuses,
                                                        Pageable pageable);

    /** One service line with its service catalog, order, and assigned technician for read-only inspection. */
    @Query("select d from ParaclinicalOrderDetail d join fetch d.service join fetch d.order "
            + "left join fetch d.technician where d.detailId = :detailId")
    Optional<ParaclinicalOrderDetail> findDetailWithOrderById(@Param("detailId") String detailId);

    /** Just the statuses of an order's service lines, to work out the status of the order. */
    @Query("select d.detailStatus from ParaclinicalOrderDetail d where d.order.orderId = :orderId")
    List<String> findStatusesByOrderId(@Param("orderId") String orderId);

    /** The service lines of all orders of an encounter in the given status, in the order they were completed. */
    @Query("select d from ParaclinicalOrderDetail d join fetch d.service "
            + "where d.order.encounter.encounterId = :encounterId and d.detailStatus = :status "
            + "order by d.completedTime, d.detailId")
    List<ParaclinicalOrderDetail> findResultsByEncounterIdAndStatus(@Param("encounterId") String encounterId,
                                                             @Param("status") String status);

    /** The service lines of all orders of an encounter that are not in the given status, in the order requested. */
    @Query("select d from ParaclinicalOrderDetail d join fetch d.service "
            + "where d.order.encounter.encounterId = :encounterId and d.detailStatus <> :status "
            + "order by d.order.orderDateTime, d.detailId")
    List<ParaclinicalOrderDetail> findByEncounterIdAndStatusNot(@Param("encounterId") String encounterId,
                                                                @Param("status") String status);

    /**
     * The service lines the patient may see: in the given status and in an order the doctor has confirmed, the most
     * recently completed first, each with its order, its visit and the number of files attached.
     */
    @Query(value = "select new com.hpms.repository.paraclinical.PatientResultRow(d.detailId, o.orderId, "
            + "s.serviceName, d.serviceType, d.completedTime, e.encounterId, "
            + "(select count(a) from MediaAttachment a where a.orderDetail = d)) "
            + "from ParaclinicalOrderDetail d join d.order o join o.encounter e join d.service s "
            + "where e.patient.patientId = :patientId and d.detailStatus = :status and o.acknowledgedAt is not null "
            + "order by d.completedTime desc, d.detailId",
            countQuery = "select count(d) from ParaclinicalOrderDetail d join d.order o join o.encounter e "
                    + "where e.patient.patientId = :patientId and d.detailStatus = :status "
                    + "and o.acknowledgedAt is not null")
    Page<PatientResultRow> findPublishedByPatient(@Param("patientId") String patientId,
                                                  @Param("status") String status, Pageable pageable);

    /** One service line with its catalog entry, its order, the doctor who ordered it and the visit's patient. */
    @Query("select d from ParaclinicalOrderDetail d join fetch d.service join fetch d.order o "
            + "join fetch o.encounter e join fetch e.patient left join fetch o.orderedBy "
            + "where d.detailId = :detailId")
    Optional<ParaclinicalOrderDetail> findWithOrderAndPatientById(@Param("detailId") String detailId);
}
