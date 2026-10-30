package com.hpms.entity.prescription;

import lombok.*;
import jakarta.persistence.*;

/**
 * Drug interaction reference matrix (Ma trận tương tác thuốc).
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
    @Column(name = "interaction_id", length = 50)
    private String interactionId;

    @Column(name = "ingredient_a", nullable = false)
    private String ingredientA;

    @Column(name = "ingredient_b", nullable = false)
    private String ingredientB;

    @Column(name = "severity", nullable = false, length = 30)
    private String severity;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;
}
