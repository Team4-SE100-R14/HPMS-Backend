package com.hpms.entity.monitoring;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Physiological threshold breach parameters snapshot.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "medical_alert_parameter")
public class MedicalAlertParameter {

    @Id
    @Column(name = "alert_param_id", length = 50)
    private String alertParamId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alert_id", nullable = false)
    private MedicalAlert alert;

    @Column(name = "parameter_name", nullable = false, length = 50)
    private String parameterName;

    @Column(name = "measured_value", nullable = false, length = 50)
    private String measuredValue;

    @Column(name = "threshold_level", nullable = false, length = 20)
    private String thresholdLevel;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
