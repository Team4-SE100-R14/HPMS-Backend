-- ==============================================================================
-- Migration V20261216100000: Who stopped a recorded drug allergy, when and why
-- ==============================================================================
--   An allergy entered by mistake is never deleted: it stops applying (is_active = FALSE) and keeps the
--   doctor, the time and the reason. Rows that were already inactive have none of the three.
-- ==============================================================================

ALTER TABLE drug_allergy_history
    ADD COLUMN deactivated_by_staff_id VARCHAR(50),
    ADD COLUMN deactivated_at          TIMESTAMP WITH TIME ZONE,
    ADD COLUMN deactivation_reason     VARCHAR(500),
    ADD CONSTRAINT fk_drug_allergy_deactivator
        FOREIGN KEY (deactivated_by_staff_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    ADD CONSTRAINT chk_drug_allergy_deactivation
        CHECK (is_active = FALSE OR deactivated_at IS NULL);
