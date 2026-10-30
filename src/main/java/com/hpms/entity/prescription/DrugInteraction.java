package com.hpms.entity.prescription;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Drug-drug interaction matrix and severity level.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "drug_interaction")
public class DrugInteraction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "interaction_id")
    private Long interactionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_medication_id", nullable = false)
    private Medication primaryMedication;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interacting_medication_id", nullable = false)
    private Medication interactingMedication;

    @Column(name = "severity_level", nullable = false, length = 50)
    private String severityLevel;

    @Column(name = "clinical_effect_description", nullable = false, columnDefinition = "TEXT")
    private String clinicalEffectDescription;

    @Builder.Default
    @Column(name = "created_at")
    private Instant createdAt = Instant.now();
}
