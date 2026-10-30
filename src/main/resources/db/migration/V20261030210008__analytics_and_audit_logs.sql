-- ==============================================================================
-- Migration V20261030210008: Analytics, AI Insights & Audit Trail
-- ==============================================================================

-- Monthly Operational Aggregated Metrics (Chỉ số hoạt động bệnh viện hàng tháng)
CREATE TABLE monthly_operational_metrics (
    metric_id                   VARCHAR(50)   PRIMARY KEY,
    report_month                VARCHAR(7)    NOT NULL UNIQUE,
    total_outpatient_visits     INT           NOT NULL DEFAULT 0,
    emergency_visits_count      INT           NOT NULL DEFAULT 0,
    total_inpatient_admissions  INT           NOT NULL DEFAULT 0,
    bed_occupancy_rate          NUMERIC(5, 2) NOT NULL DEFAULT 0.0,
    avg_length_of_stay_days     NUMERIC(5, 2) NOT NULL DEFAULT 0.0,
    top_diseases_json           JSONB         DEFAULT '[]'::jsonb,
    total_prescriptions         INT           NOT NULL DEFAULT 0,
    safety_override_count       INT           NOT NULL DEFAULT 0,
    is_closed                   BOOLEAN       NOT NULL DEFAULT FALSE,
    closed_at                   TIMESTAMP WITH TIME ZONE,
    created_at                  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Monthly AI Hospital Operational Insight Report (Báo cáo phân tích AI hàng tháng)
CREATE TABLE monthly_ai_report (
    report_id              VARCHAR(50) PRIMARY KEY,
    report_month           VARCHAR(7)  NOT NULL,
    comparison_period      VARCHAR(50),
    input_metrics_snapshot JSONB,
    ai_insight_full        TEXT,
    ai_insight_summary     TEXT,
    fact_check_status      VARCHAR(30),
    trigger_mode           VARCHAR(30),
    triggered_by_admin_id  VARCHAR(50),
    generated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    email_dispatched_at    TIMESTAMP WITH TIME ZONE,
    zalo_dispatched_at     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_monthly_ai_admin FOREIGN KEY (triggered_by_admin_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL
);

-- Report Export Historical Log (Nhật ký trích xuất báo cáo dữ liệu)
CREATE TABLE report_export_log (
    report_export_id     VARCHAR(50)  PRIMARY KEY,
    report_code          VARCHAR(50)  NOT NULL,
    report_name          VARCHAR(255) NOT NULL,
    generated_by_user_id VARCHAR(50),
    generated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    filter_criteria_json JSONB,
    output_format        VARCHAR(20)  NOT NULL,
    file_name            VARCHAR(255) NOT NULL,
    row_count            BIGINT       NOT NULL DEFAULT 0,
    sha256_hash          VARCHAR(64),
    status               VARCHAR(30)  NOT NULL,
    duration_ms          INT          NOT NULL DEFAULT 0,
    CONSTRAINT fk_report_export_user FOREIGN KEY (generated_by_user_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL
);

-- Append-Only System Audit Log (Nhật ký kiểm toán hệ thống PHI/HIPAA)
CREATE TABLE system_audit_log (
    log_id           VARCHAR(50) PRIMARY KEY,
    actor_id         VARCHAR(50),
    action_timestamp TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    action_type      VARCHAR(50)  NOT NULL,
    data_entity      VARCHAR(100) NOT NULL,
    target_id        VARCHAR(50),
    outcome          VARCHAR(20)  NOT NULL,
    change_diff      JSONB,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audit_log_actor FOREIGN KEY (actor_id) REFERENCES user_account(user_id) ON DELETE SET NULL,
    CONSTRAINT chk_audit_log_action CHECK (action_type IN ('LOGIN', 'LOGOUT', 'VIEW', 'ADD', 'UPDATE', 'CANCEL', 'LOCK', 'AUTO_LOCK', 'DELETE', 'EXPORT')),
    CONSTRAINT chk_audit_log_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE'))
);

-- Indexes for Analytics & Audit Trails
CREATE INDEX idx_audit_log_timestamp ON system_audit_log(action_timestamp);
CREATE INDEX idx_audit_log_actor     ON system_audit_log(actor_id);
CREATE INDEX idx_audit_log_entity    ON system_audit_log(data_entity, target_id);
CREATE INDEX idx_report_export_user  ON report_export_log(generated_by_user_id);
CREATE INDEX idx_monthly_ai_month    ON monthly_ai_report(report_month);
