package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.MediaAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MediaAttachmentRepository extends JpaRepository<MediaAttachment, String> {

    @Query("select a from MediaAttachment a join fetch a.orderDetail where a.orderDetail.detailId in :detailIds order by a.uploadedAt, a.attachmentId")
    List<MediaAttachment> findByDetailIds(@Param("detailIds") Collection<String> detailIds);

    /** Total size in bytes of every file attached to the order's service lines. */
    @Query("select coalesce(sum(a.fileSizeBytes), 0) from MediaAttachment a where a.orderDetail.order.orderId = :orderId")
    long sumSizeByOrderId(@Param("orderId") String orderId);

    long countByOrderDetailDetailId(String detailId);

    boolean existsByFilePath(String filePath);

    /** The attachment stored under this object key, with who uploaded it. */
    @Query("select a from MediaAttachment a left join fetch a.uploadedByStaff where a.filePath = :filePath")
    java.util.Optional<MediaAttachment> findByFilePath(@Param("filePath") String filePath);

    /**
     * The attachment for a download-URL request, with the full chain needed to check access and build the response
     * in one query: the order-detail, its order, the encounter and the patient.
     */
    @Query("select a from MediaAttachment a "
            + "join fetch a.orderDetail d join fetch d.order o join fetch o.encounter e join fetch e.patient "
            + "where a.attachmentId = :attachmentId")
    java.util.Optional<MediaAttachment> findByIdForDownload(@Param("attachmentId") String attachmentId);
}
