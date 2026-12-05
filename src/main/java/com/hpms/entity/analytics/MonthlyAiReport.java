package com.hpms.entity.analytics;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

/**
 * Monthly AI-generated clinical and operational insight report.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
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

    @JdbcTypeCode(SqlTypes.JSON)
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

    @Builder.Default
    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt = Instant.now();

    @Column(name = "email_dispatched_at")
    private Instant emailDispatchedAt;

    @Column(name = "zalo_dispatched_at")
    private Instant zaloDispatchedAt;
}
