package com.hpms.entity.prescription;

import lombok.*;
import jakarta.persistence.*;

/**
 * Prescription line item containing medication, dosage, and frequency.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "prescription_detail")
public class PrescriptionDetail {

    @Id
    @Column(name = "detail_id", length = 50)
    private String detailId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "prescription_id", nullable = false)
    private Prescription prescription;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "medication_id", nullable = false)
    private Medication medication;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "dosage_instructions")
    private String dosageInstructions;

    @Column(name = "administration_route", length = 50)
    private String administrationRoute;

    @Column(name = "usage_frequency", length = 100)
    private String usageFrequency;

    @Column(name = "duration_days", nullable = false)
    private Integer durationDays;
}
