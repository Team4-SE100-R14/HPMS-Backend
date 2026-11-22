package com.hpms.entity.paraclinical;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Individual test service item within a paraclinical order.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "paraclinical_order_detail")
public class ParaclinicalOrderDetail {

    @Id
    @Column(name = "detail_id", length = 50)
    private String detailId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private ParaclinicalOrder order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_code", nullable = false)
    private ParaclinicalService service;

    @Column(name = "service_type", nullable = false, length = 50)
    private String serviceType;

    @Column(name = "quantitative_result", columnDefinition = "TEXT")
    private String quantitativeResult;

    @Column(name = "qualitative_conclusion", columnDefinition = "TEXT")
    private String qualitativeConclusion;

    @Builder.Default
    @Column(name = "detail_status", nullable = false, length = 30)
    private String detailStatus = "PENDING";

    /** When a technician took the service over (intake). */
    @Column(name = "started_time")
    private Instant startedTime;

    @Column(name = "completed_time")
    private Instant completedTime;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "technician_id")
    private MedicalStaff technician;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
