package com.hpms.entity.prescription;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Hospital pharmaceutical medication formulary.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "medication")
public class Medication {

    @Id
    @Column(name = "medication_id", length = 50)
    private String medicationId;

    @Column(name = "commercial_name", nullable = false)
    private String commercialName;

    @Column(name = "active_ingredient", nullable = false)
    private String activeIngredient;

    @Column(name = "dosage_strength", nullable = false, length = 100)
    private String dosageStrength;

    @Column(name = "unit_of_measure", nullable = false, length = 50)
    private String unitOfMeasure;

    @Column(name = "administration_route", nullable = false, length = 50)
    private String administrationRoute;

    @Column(name = "medication_code", length = 50, unique = true)
    private String medicationCode;

    @Column(name = "dosage_form", length = 100)
    private String dosageForm;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
