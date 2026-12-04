package com.hpms.entity.monitoring;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The thresholds of one vital sign parameter (REQ-REC-02). A bound that is {@code null} is not used.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "vital_threshold_config")
public class VitalThresholdConfig {

    @Id
    @Column(name = "parameter_name", length = 30)
    private String parameterName;

    @Column(name = "red_low_max")
    private BigDecimal redLowMax;

    @Column(name = "yellow_low_max")
    private BigDecimal yellowLowMax;

    @Column(name = "yellow_high_min")
    private BigDecimal yellowHighMin;

    @Column(name = "red_high_min")
    private BigDecimal redHighMin;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
