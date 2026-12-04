package com.hpms.entity.monitoring;

import lombok.*;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.InpatientRecord;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Real-time critical physiological emergency alert incident.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "medical_alert")
public class MedicalAlert {

    @Id
    @Column(name = "alert_id", length = 50)
    private String alertId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vitals_id", nullable = false)
    private VitalSignsRecord vitalsRecord;

    @Builder.Default
    @Column(name = "detected_time", nullable = false)
    private Instant detectedTime = Instant.now();

    @Column(name = "severity", nullable = false, length = 20)
    private String severity;

    @Column(name = "violating_parameters", columnDefinition = "TEXT")
    private String violatingParameters;

    @Column(name = "patient_location")
    private String patientLocation;

    @Builder.Default
    @Column(name = "notification_channel", length = 50)
    private String notificationChannel = "SSE";

    @Builder.Default
    @Column(name = "processing_status", nullable = false, length = 30)
    private String processingStatus = "TRIGGERED";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "handled_by_staff_id")
    private MedicalStaff handledByStaff;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inpatient_id")
    private InpatientRecord inpatientRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_code")
    private Department department;

    @Column(name = "alert_code", length = 50)
    private String alertCode;

    /** The number the alert was broadcast under (SSE event id); null until it is broadcast. */
    @Column(name = "event_sequence")
    private Long eventSequence;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
