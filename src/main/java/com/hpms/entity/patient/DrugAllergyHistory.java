package com.hpms.entity.patient;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Patient pharmaceutical allergen sensitivity.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "drug_allergy_history")
public class DrugAllergyHistory {

    @Id
    @Column(name = "allergy_id", length = 50)
    private String allergyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @Column(name = "active_ingredient", nullable = false)
    private String activeIngredient;

    @Column(name = "severity", nullable = false, length = 30)
    private String severity;

    @Column(name = "clinical_manifestation", columnDefinition = "TEXT")
    private String clinicalManifestation;

    @Builder.Default
    @Column(name = "recorded_date", nullable = false)
    private LocalDate recordedDate = LocalDate.now();

    @Column(name = "allergy_code", length = 20)
    private String allergyCode;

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
