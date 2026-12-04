package com.hpms.entity.monitoring;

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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The level of one parameter of one evaluated sheet. Kept for every parameter, breached or not, because the
 * cooldown needs the level of the previous sheet and a trend chart needs the whole history.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "vital_parameter_result")
public class VitalParameterResult {

    @Id
    @Column(name = "result_id", length = 50)
    private String resultId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vitals_id", nullable = false)
    private VitalSignsRecord vitalsRecord;

    @Column(name = "inpatient_id", nullable = false, length = 50)
    private String inpatientId;

    @Column(name = "parameter_name", nullable = false, length = 30)
    private String parameterName;

    @Column(name = "measured_value")
    private BigDecimal measuredValue;

    @Column(name = "threshold_level", nullable = false, length = 10)
    private String thresholdLevel;

    @Column(name = "measured_at", nullable = false)
    private Instant measuredAt;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;
}
