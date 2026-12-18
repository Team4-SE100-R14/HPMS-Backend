package com.hpms.entity.transfer;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.patient.Patient;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

/**
 * The signed form that sends a patient to another hospital, written from an outpatient visit. What was signed never
 * changes, the database refuses it; only the part that follows the form to its end does.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "hospital_transfer")
public class HospitalTransfer {

    @Id
    @Column(name = "transfer_id", length = 50)
    private String transferId;

    @Column(name = "encounter_id", nullable = false, length = 50, updatable = false)
    private String encounterId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_id", nullable = false, updatable = false)
    private Patient patient;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "destination_name", nullable = false, updatable = false)
    private String destinationName;

    @Column(name = "destination_address", length = 500, updatable = false)
    private String destinationAddress;

    @Column(name = "destination_contact_name", length = 100, updatable = false)
    private String destinationContactName;

    @Column(name = "destination_contact_phone", length = 20, updatable = false)
    private String destinationContactPhone;

    @Column(name = "urgency", nullable = false, length = 20, updatable = false)
    private String urgency;

    @Column(name = "reason", nullable = false, length = 30, updatable = false)
    private String reason;

    @Column(name = "consultation_opinion", columnDefinition = "TEXT", updatable = false)
    private String consultationOpinion;

    @Column(name = "requested_by", length = 100, updatable = false)
    private String requestedBy;

    @Column(name = "insurance_notice_confirmed", nullable = false, updatable = false)
    private boolean insuranceNoticeConfirmed;

    @Column(name = "condition_at_transfer", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String conditionAtTransfer;

    @Column(name = "treatment_plan", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String treatmentPlan;

    @Column(name = "procedures_performed", columnDefinition = "TEXT", updatable = false)
    private String proceduresPerformed;

    @Column(name = "transport_means", nullable = false, length = 30, updatable = false)
    private String transportMeans;

    @Column(name = "escort_name", length = 100, updatable = false)
    private String escortName;

    @Column(name = "escort_title", length = 30, updatable = false)
    private String escortTitle;

    @Column(name = "escort_qualification", updatable = false)
    private String escortQualification;

    /** The patient or the representative the transfer was explained to. */
    @Column(name = "explained_to", nullable = false, length = 100, updatable = false)
    private String explainedTo;

    /** Set only for a patient with a health insurance number, like {@link #validUntil}. */
    @Column(name = "insurance_validity", length = 30, updatable = false)
    private String insuranceValidity;

    @Column(name = "valid_until", updatable = false)
    private LocalDate validUntil;

    /** The medical summary as it was when the form was signed ({@code TransferClinicalSummary} as JSON). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "clinical_summary", nullable = false, columnDefinition = "jsonb", updatable = false)
    private String clinicalSummary;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signed_by", nullable = false, updatable = false)
    private MedicalStaff signedBy;

    @Column(name = "signed_at", nullable = false, updatable = false)
    private Instant signedAt;

    @Column(name = "idempotency_key", nullable = false, length = 64, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", nullable = false, length = 64, updatable = false)
    private String requestFingerprint;

    @Column(name = "cancel_reason")
    private String cancelReason;

    /** Empty when the 24-hour job cancelled the form. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelled_by")
    private MedicalStaff cancelledBy;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "departed_at")
    private Instant departedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "departure_confirmed_by")
    private MedicalStaff departureConfirmedBy;

    /** The condition found by the last check before an emergency departure. */
    @Column(name = "final_condition", columnDefinition = "TEXT")
    private String finalCondition;

    @Column(name = "equipment_confirmed")
    private Boolean equipmentConfirmed;
}
