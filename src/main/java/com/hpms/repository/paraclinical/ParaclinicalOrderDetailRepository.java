package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ParaclinicalOrderDetailRepository extends JpaRepository<ParaclinicalOrderDetail, String> {

    /** The service lines of an order, in the order they were requested, with their catalog entry. */
    @Query("select d from ParaclinicalOrderDetail d join fetch d.service left join fetch d.technician "
            + "where d.order.orderId = :orderId order by d.detailId")
    List<ParaclinicalOrderDetail> findByOrderId(@Param("orderId") String orderId);

    /** Just the statuses of an order's service lines, to work out the status of the order. */
    @Query("select d.detailStatus from ParaclinicalOrderDetail d where d.order.orderId = :orderId")
    List<String> findStatusesByOrderId(@Param("orderId") String orderId);
}
