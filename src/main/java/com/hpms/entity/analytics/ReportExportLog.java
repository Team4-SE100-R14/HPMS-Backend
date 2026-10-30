package com.hpms.entity.analytics;

import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Export audit log for generated hospital reports.
 */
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
    private MedicalStaff generatedByUser;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt = Instant.now();

    @Column(name = "filter_criteria_json", columnDefinition = "jsonb")
    private String filterCriteriaJson;

    @Column(name = "output_format", nullable = false, length = 20)
    private String outputFormat;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "row_count", nullable = false)
    private Long rowCount = 0L;

    @Column(name = "sha256_hash", length = 64)
    private String sha256Hash;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "duration_ms", nullable = false)
    private Integer durationMs = 0;

    public ReportExportLog() {
    }

    public String getReportExportId() {
        return this.reportExportId;
    }

    public void setReportExportId(String reportExportId) {
        this.reportExportId = reportExportId;
    }

    public String getReportCode() {
        return this.reportCode;
    }

    public void setReportCode(String reportCode) {
        this.reportCode = reportCode;
    }

    public String getReportName() {
        return this.reportName;
    }

    public void setReportName(String reportName) {
        this.reportName = reportName;
    }

    public MedicalStaff getGeneratedByUser() {
        return this.generatedByUser;
    }

    public void setGeneratedByUser(MedicalStaff generatedByUser) {
        this.generatedByUser = generatedByUser;
    }

    public Instant getGeneratedAt() {
        return this.generatedAt;
    }

    public void setGeneratedAt(Instant generatedAt) {
        this.generatedAt = generatedAt;
    }

    public String getFilterCriteriaJson() {
        return this.filterCriteriaJson;
    }

    public void setFilterCriteriaJson(String filterCriteriaJson) {
        this.filterCriteriaJson = filterCriteriaJson;
    }

    public String getOutputFormat() {
        return this.outputFormat;
    }

    public void setOutputFormat(String outputFormat) {
        this.outputFormat = outputFormat;
    }

    public String getFileName() {
        return this.fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public Long getRowCount() {
        return this.rowCount;
    }

    public void setRowCount(Long rowCount) {
        this.rowCount = rowCount;
    }

    public String getSha256Hash() {
        return this.sha256Hash;
    }

    public void setSha256Hash(String sha256Hash) {
        this.sha256Hash = sha256Hash;
    }

    public String getStatus() {
        return this.status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getDurationMs() {
        return this.durationMs;
    }

    public void setDurationMs(Integer durationMs) {
        this.durationMs = durationMs;
    }

}
