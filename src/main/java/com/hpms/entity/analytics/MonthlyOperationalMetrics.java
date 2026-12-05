package com.hpms.entity.analytics;

import lombok.*;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Aggregated hospital monthly clinical operations and KPI metrics.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "monthly_operational_metrics")
public class MonthlyOperationalMetrics {

    @Id
    @Column(name = "metric_id", length = 50)
    private String metricId;

    @Column(name = "report_month", nullable = false, unique = true, length = 7)
    private String reportMonth;

    @Builder.Default
    @Column(name = "total_outpatient_visits", nullable = false)
    private Integer totalOutpatientVisits = 0;

    @Builder.Default
    @Column(name = "emergency_visits_count", nullable = false)
    private Integer emergencyVisitsCount = 0;

    @Builder.Default
    @Column(name = "total_inpatient_admissions", nullable = false)
    private Integer totalInpatientAdmissions = 0;

    @Builder.Default
    @Column(name = "bed_occupancy_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal bedOccupancyRate = BigDecimal.ZERO;

    @Builder.Default
    @Column(name = "avg_length_of_stay_days", nullable = false, precision = 5, scale = 2)
    private BigDecimal avgLengthOfStayDays = BigDecimal.ZERO;

    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "top_diseases_json", columnDefinition = "jsonb")
    private String topDiseasesJson = "[]";

    @Builder.Default
    @Column(name = "total_prescriptions", nullable = false)
    private Integer totalPrescriptions = 0;

    @Builder.Default
    @Column(name = "safety_override_count", nullable = false)
    private Integer safetyOverrideCount = 0;

    @Builder.Default
    @Column(name = "is_closed", nullable = false)
    private Boolean isClosed = false;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
