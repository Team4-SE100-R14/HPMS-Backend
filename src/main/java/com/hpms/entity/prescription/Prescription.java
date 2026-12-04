package com.hpms.entity.prescription;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.PrescriptionStatus;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Electronic outpatient/inpatient medication prescription header.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "prescription")
public class Prescription {

    @Id
    @Column(name = "prescription_id", length = 50)
    private String prescriptionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id", nullable = false)
    private ClinicalEncounter encounter;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id", nullable = false)
    private MedicalStaff doctor;

    @Builder.Default
    @Column(name = "prescribed_date_time", nullable = false)
    private Instant prescribedDateTime = Instant.now();

    @Column(name = "doctor_instructions", length = 500)
    private String doctorInstructions;

    @Builder.Default
    @Column(name = "status", nullable = false, length = 30)
    private String status = PrescriptionStatus.DRAFT.name();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_prescription_id")
    private Prescription parentPrescription;

    @Column(name = "replacement_reason", columnDefinition = "TEXT")
    private String replacementReason;

    @Column(name = "prescription_code", length = 50)
    private String prescriptionCode;

    /** The client's key of the request that created this prescription; {@code null} when it sent none. */
    @Column(name = "idempotency_key", length = 64, updatable = false)
    private String idempotencyKey;

    /** SHA-256 of that request, so that the same key with a different request is told apart from a retry. */
    @Column(name = "request_fingerprint", length = 64, updatable = false)
    private String requestFingerprint;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
