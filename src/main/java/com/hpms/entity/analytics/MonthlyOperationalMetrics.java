package com.hpms.entity.analytics;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Aggregated hospital monthly clinical operations and KPI metrics.
 */
@Entity
@Table(name = "monthly_operational_metrics")
public class MonthlyOperationalMetrics {

    @Id
    @Column(name = "metric_id", length = 50)
    private String metricId;

    @Column(name = "report_month", nullable = false, unique = true, length = 7)
    private String reportMonth;

    @Column(name = "total_outpatient_visits", nullable = false)
    private Integer totalOutpatientVisits = 0;

    @Column(name = "emergency_visits_count", nullable = false)
    private Integer emergencyVisitsCount = 0;

    @Column(name = "total_inpatient_admissions", nullable = false)
    private Integer totalInpatientAdmissions = 0;

    @Column(name = "bed_occupancy_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal bedOccupancyRate = BigDecimal.ZERO;

    @Column(name = "avg_length_of_stay_days", nullable = false, precision = 5, scale = 2)
    private BigDecimal avgLengthOfStayDays = BigDecimal.ZERO;

    @Column(name = "top_diseases_json", columnDefinition = "jsonb")
    private String topDiseasesJson = "[]";

    @Column(name = "total_prescriptions", nullable = false)
    private Integer totalPrescriptions = 0;

    @Column(name = "safety_override_count", nullable = false)
    private Integer safetyOverrideCount = 0;

    @Column(name = "is_closed", nullable = false)
    private Boolean isClosed = false;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public MonthlyOperationalMetrics() {
    }

    public String getMetricId() {
        return this.metricId;
    }

    public void setMetricId(String metricId) {
        this.metricId = metricId;
    }

    public String getReportMonth() {
        return this.reportMonth;
    }

    public void setReportMonth(String reportMonth) {
        this.reportMonth = reportMonth;
    }

    public Integer getTotalOutpatientVisits() {
        return this.totalOutpatientVisits;
    }

    public void setTotalOutpatientVisits(Integer totalOutpatientVisits) {
        this.totalOutpatientVisits = totalOutpatientVisits;
    }

    public Integer getEmergencyVisitsCount() {
        return this.emergencyVisitsCount;
    }

    public void setEmergencyVisitsCount(Integer emergencyVisitsCount) {
        this.emergencyVisitsCount = emergencyVisitsCount;
    }

    public Integer getTotalInpatientAdmissions() {
        return this.totalInpatientAdmissions;
    }

    public void setTotalInpatientAdmissions(Integer totalInpatientAdmissions) {
        this.totalInpatientAdmissions = totalInpatientAdmissions;
    }

    public BigDecimal getBedOccupancyRate() {
        return this.bedOccupancyRate;
    }

    public void setBedOccupancyRate(BigDecimal bedOccupancyRate) {
        this.bedOccupancyRate = bedOccupancyRate;
    }

    public BigDecimal getAvgLengthOfStayDays() {
        return this.avgLengthOfStayDays;
    }

    public void setAvgLengthOfStayDays(BigDecimal avgLengthOfStayDays) {
        this.avgLengthOfStayDays = avgLengthOfStayDays;
    }

    public String getTopDiseasesJson() {
        return this.topDiseasesJson;
    }

    public void setTopDiseasesJson(String topDiseasesJson) {
        this.topDiseasesJson = topDiseasesJson;
    }

    public Integer getTotalPrescriptions() {
        return this.totalPrescriptions;
    }

    public void setTotalPrescriptions(Integer totalPrescriptions) {
        this.totalPrescriptions = totalPrescriptions;
    }

    public Integer getSafetyOverrideCount() {
        return this.safetyOverrideCount;
    }

    public void setSafetyOverrideCount(Integer safetyOverrideCount) {
        this.safetyOverrideCount = safetyOverrideCount;
    }

    public Boolean getIsClosed() {
        return this.isClosed;
    }

    public void setIsClosed(Boolean isClosed) {
        this.isClosed = isClosed;
    }

    public Instant getClosedAt() {
        return this.closedAt;
    }

    public void setClosedAt(Instant closedAt) {
        this.closedAt = closedAt;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
