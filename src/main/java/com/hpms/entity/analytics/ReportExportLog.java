package com.hpms.entity.analytics;

import lombok.*;
import com.hpms.entity.auth.UserAccount;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Export audit log for generated hospital reports.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "report_export_log")
public class ReportExportLog {

    @Id
    @Column(name = "report_export_id", length = 50)
    private String reportExportId;

    @Column(name = "report_code", nullable = false, length = 50)
    private String reportCode;

    @Column(name = "report_name", nullable = false)
    private String reportName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "generated_by_user_id")
    private UserAccount generatedByUser;

    @Builder.Default
    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt = Instant.now();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "filter_criteria_json", columnDefinition = "jsonb")
    private String filterCriteriaJson;

    @Column(name = "output_format", nullable = false, length = 20)
    private String outputFormat;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Builder.Default
    @Column(name = "row_count", nullable = false)
    private Long rowCount = 0L;

    @Column(name = "sha256_hash", length = 64)
    private String sha256Hash;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Builder.Default
    @Column(name = "duration_ms", nullable = false)
    private Integer durationMs = 0;
}
