package com.hpms.entity.paraclinical;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Paraclinical laboratory/imaging test order sheet.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "paraclinical_order")
public class ParaclinicalOrder {

    @Id
    @Column(name = "order_id", length = 50)
    private String orderId;

    /** An encounter may have several orders, one after the other; at most one is open (see {@link #acknowledgedAt}). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id", nullable = false)
    private ClinicalEncounter encounter;

    @Builder.Default
    @Column(name = "order_date_time", nullable = false)
    private Instant orderDateTime = Instant.now();

    @Column(name = "provisional_diagnosis", length = 500)
    private String provisionalDiagnosis;

    @Builder.Default
    @Column(name = "overall_status", nullable = false, length = 30)
    private String overallStatus = "PENDING";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ordered_by")
    private MedicalStaff orderedBy;

    /**
     * When the ordering doctor confirmed reading the results; null while the order is open. An order stays open until
     * then, and the encounter stays in "awaiting results" with it (diagram 3: the doctor reads the results).
     */
    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "acknowledged_by")
    private MedicalStaff acknowledgedBy;

    /** The {@code Idempotency-Key} of the request that created the order, if the client sent one. */
    @Column(name = "idempotency_key", length = 64)
    private String idempotencyKey;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
