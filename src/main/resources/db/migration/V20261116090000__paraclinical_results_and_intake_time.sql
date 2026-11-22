-- ==============================================================================
-- Migration V20261116090000: Paraclinical result entry (UC-CLS-02, UC-CLS-03)
-- ==============================================================================
--   * quantitative_result becomes TEXT: a panel of values with units and reference ranges is written as one
--     text of up to 2000 characters (REQ-PARAC-03), which does not fit in VARCHAR(255). The length limit is
--     enforced by the application.
--   * started_time records when a technician took the service over (REQ-PARAC-02, "processing start timestamp").
--   * A stored file is identified by its object key (file_path), which must be unique so one upload cannot be
--     attached twice.
--   * A finished result is legally part of the record: once a service is COMPLETED the database refuses to change
--     or delete it or its files, so a bug, a script or a manual UPDATE cannot rewrite a technician's finding.
--     TRUNCATE is not covered (row-level triggers do not fire on it); tests rely on that to reset the database.

ALTER TABLE paraclinical_order_detail ALTER COLUMN quantitative_result TYPE TEXT;
ALTER TABLE paraclinical_order_detail ADD COLUMN started_time TIMESTAMP WITH TIME ZONE;

ALTER TABLE media_attachment ADD CONSTRAINT uq_media_attachment_path UNIQUE (file_path);

-- the technician worklist filters by modality and status
CREATE INDEX idx_paraclinical_det_status ON paraclinical_order_detail(service_type, detail_status);

CREATE OR REPLACE FUNCTION reject_completed_detail_change() RETURNS trigger AS $$
BEGIN
    IF OLD.detail_status = 'COMPLETED' THEN
        RAISE EXCEPTION 'paraclinical_order_detail % is completed and cannot be changed or deleted', OLD.detail_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_paraclinical_detail_completed
    BEFORE UPDATE OR DELETE ON paraclinical_order_detail
    FOR EACH ROW EXECUTE FUNCTION reject_completed_detail_change();

CREATE OR REPLACE FUNCTION reject_completed_media_change() RETURNS trigger AS $$
DECLARE
    target_detail VARCHAR(50);
BEGIN
    IF TG_OP = 'INSERT' THEN
        target_detail := NEW.detail_id;
    ELSE
        target_detail := OLD.detail_id;
    END IF;
    IF EXISTS (SELECT 1 FROM paraclinical_order_detail
               WHERE detail_id = target_detail AND detail_status = 'COMPLETED') THEN
        RAISE EXCEPTION 'files of completed paraclinical_order_detail % cannot be changed', target_detail
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_media_attachment_completed
    BEFORE INSERT OR UPDATE OR DELETE ON media_attachment
    FOR EACH ROW EXECUTE FUNCTION reject_completed_media_change();
