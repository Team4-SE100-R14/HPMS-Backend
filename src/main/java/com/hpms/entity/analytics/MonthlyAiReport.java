package com.hpms.entity.analytics;

import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Monthly AI-generated clinical and operational insight report.
 */
@Entity
@Table(name = "monthly_ai_report")
public class MonthlyAiReport {

    @Id
    @Column(name = "report_id", length = 50)
    private String reportId;

    @Column(name = "report_month", nullable = false, length = 7)
    private String reportMonth;

    @Column(name = "comparison_period", length = 50)
    private String comparisonPeriod;

    @Column(name = "input_metrics_snapshot", columnDefinition = "jsonb")
    private String inputMetricsSnapshot;

    @Column(name = "ai_insight_full", columnDefinition = "TEXT")
    private String aiInsightFull;

    @Column(name = "ai_insight_summary", columnDefinition = "TEXT")
    private String aiInsightSummary;

    @Column(name = "fact_check_status", length = 30)
    private String factCheckStatus;

    @Column(name = "trigger_mode", length = 30)
    private String triggerMode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "triggered_by_admin_id")
    private MedicalStaff triggeredByAdmin;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt = Instant.now();

    @Column(name = "email_dispatched_at")
    private Instant emailDispatchedAt;

    @Column(name = "zalo_dispatched_at")
    private Instant zaloDispatchedAt;

    public MonthlyAiReport() {
    }

    public String getReportId() {
        return this.reportId;
    }

    public void setReportId(String reportId) {
        this.reportId = reportId;
    }

    public String getReportMonth() {
        return this.reportMonth;
    }

    public void setReportMonth(String reportMonth) {
        this.reportMonth = reportMonth;
    }

    public String getComparisonPeriod() {
        return this.comparisonPeriod;
    }

    public void setComparisonPeriod(String comparisonPeriod) {
        this.comparisonPeriod = comparisonPeriod;
    }

    public String getInputMetricsSnapshot() {
        return this.inputMetricsSnapshot;
    }

    public void setInputMetricsSnapshot(String inputMetricsSnapshot) {
        this.inputMetricsSnapshot = inputMetricsSnapshot;
    }

    public String getAiInsightFull() {
        return this.aiInsightFull;
    }

    public void setAiInsightFull(String aiInsightFull) {
        this.aiInsightFull = aiInsightFull;
    }

    public String getAiInsightSummary() {
        return this.aiInsightSummary;
    }

    public void setAiInsightSummary(String aiInsightSummary) {
        this.aiInsightSummary = aiInsightSummary;
    }

    public String getFactCheckStatus() {
        return this.factCheckStatus;
    }

    public void setFactCheckStatus(String factCheckStatus) {
        this.factCheckStatus = factCheckStatus;
    }

    public String getTriggerMode() {
        return this.triggerMode;
    }

    public void setTriggerMode(String triggerMode) {
        this.triggerMode = triggerMode;
    }

    public MedicalStaff getTriggeredByAdmin() {
        return this.triggeredByAdmin;
    }

    public void setTriggeredByAdmin(MedicalStaff triggeredByAdmin) {
        this.triggeredByAdmin = triggeredByAdmin;
    }

    public Instant getGeneratedAt() {
        return this.generatedAt;
    }

    public void setGeneratedAt(Instant generatedAt) {
        this.generatedAt = generatedAt;
    }

    public Instant getEmailDispatchedAt() {
        return this.emailDispatchedAt;
    }

    public void setEmailDispatchedAt(Instant emailDispatchedAt) {
        this.emailDispatchedAt = emailDispatchedAt;
    }

    public Instant getZaloDispatchedAt() {
        return this.zaloDispatchedAt;
    }

    public void setZaloDispatchedAt(Instant zaloDispatchedAt) {
        this.zaloDispatchedAt = zaloDispatchedAt;
    }

}
