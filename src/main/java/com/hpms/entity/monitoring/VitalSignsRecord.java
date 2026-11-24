package com.hpms.entity.monitoring;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.inpatient.InpatientRecord;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Vital signs telemetry and triage measurements.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "vital_signs_record")
public class VitalSignsRecord {

    @Id
    @Column(name = "vitals_id", length = 50)
    private String vitalsId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inpatient_id")
    private InpatientRecord inpatientRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id")
    private ClinicalEncounter encounter;

    @Column(name = "measurement_context", nullable = false, length = 30)
    private String measurementContext;

    @Builder.Default
    @Column(name = "recorded_date_time", nullable = false)
    private Instant recordedDateTime = Instant.now();

    @Column(name = "pulse_rate")
    private Integer pulseRate;

    @Column(name = "temperature", precision = 4, scale = 1)
    private BigDecimal temperature;

    @Column(name = "systolic_bp")
    private Integer systolicBp;

    @Column(name = "diastolic_bp")
    private Integer diastolicBp;

    @Column(name = "respiratory_rate")
    private Integer respiratoryRate;

    @Column(name = "spo2")
    private Integer spo2;

    @Column(name = "consciousness_level", length = 5)
    private String consciousnessLevel;

    @Builder.Default
    @Column(name = "supplemental_oxygen", nullable = false)
    private Boolean supplementalOxygen = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_by")
    private MedicalStaff recordedBy;

    @Column(name = "completeness_status", length = 30)
    private String completenessStatus;

    @Column(name = "vitals_code", length = 50)
    private String vitalsCode;

    /** Set when the sheet is voided; a voided sheet is ignored by charts and by later evaluations. */
    @Column(name = "voided_at")
    private Instant voidedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voided_by")
    private MedicalStaff voidedBy;

    @Column(name = "void_reason")
    private String voidReason;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
