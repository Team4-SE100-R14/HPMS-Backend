package com.hpms.entity.prescription;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

/**
 * Safety check audit record for drug allergies and DDI conflicts.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "medication_safety_check")
public class MedicationSafetyCheck {

    @Id
    @Column(name = "check_id", length = 50)
    private String checkId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "prescription_id", nullable = false)
    private Prescription prescription;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id", nullable = false)
    private MedicalStaff doctor;

    @Builder.Default
    @Column(name = "evaluation_date_time", nullable = false)
    private Instant evaluationDateTime = Instant.now();

    @Column(name = "allergy_check_result", length = 50)
    private String allergyCheckResult;

    @Column(name = "allergy_severity", length = 50)
    private String allergySeverity;

    @Column(name = "ddi_check_result", length = 50)
    private String ddiCheckResult;

    @Column(name = "ddi_severity", length = 50)
    private String ddiSeverity;

    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "warning_list_json", columnDefinition = "jsonb")
    private String warningListJson = "[]";

    @Column(name = "system_decision", nullable = false, length = 30)
    private String systemDecision;

    @Column(name = "clinical_justification", columnDefinition = "TEXT")
    private String clinicalJustification;

    @Builder.Default
    @Column(name = "interaction_source", length = 50)
    private String interactionSource = "rxcheck / internal";

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
