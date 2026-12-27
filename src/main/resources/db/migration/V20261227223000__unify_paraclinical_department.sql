-- ==============================================================================
-- Migration V20261227223000: Unify Paraclinical Departments into DEP_PARACLINICAL
-- ==============================================================================
-- Consolidates legacy Laboratory (DEP_LABORATORY) and Radiology (DEP_RADIOLOGY)
-- into a single unified Paraclinical department (DEP_PARACLINICAL — Khoa Cận lâm sàng)
-- on already-seeded databases while preserving any historical references safely.
-- On a fresh unseeded database (no legacy rows), this migration is a clean no-op.
-- ==============================================================================

-- 1. Ensure DEP_PARACLINICAL exists whenever legacy paraclinical departments exist
INSERT INTO department (department_code, department_name, department_type, has_beds, is_active)
SELECT 'DEP_PARACLINICAL', 'Khoa Cận lâm sàng', 'PARACLINICAL', FALSE, TRUE
WHERE EXISTS (
    SELECT 1 FROM department WHERE department_code IN ('DEP_LABORATORY', 'DEP_RADIOLOGY')
)
ON CONFLICT (department_code) DO NOTHING;

-- 2. Reassign staff primary department from legacy lab/radiology to DEP_PARACLINICAL
UPDATE medical_staff
SET department_code = 'DEP_PARACLINICAL'
WHERE department_code IN ('DEP_LABORATORY', 'DEP_RADIOLOGY')
  AND EXISTS (SELECT 1 FROM department WHERE department_code = 'DEP_PARACLINICAL');

-- 3. Reassign staff_department cross-assignments without creating duplicate links
INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'sd_cls_' || left(sd.staff_id, 40), 'DEP_PARACLINICAL', sd.staff_id
FROM (
    SELECT DISTINCT staff_id
    FROM staff_department
    WHERE department_code IN ('DEP_LABORATORY', 'DEP_RADIOLOGY')
) sd
WHERE EXISTS (SELECT 1 FROM department WHERE department_code = 'DEP_PARACLINICAL')
  AND NOT EXISTS (
      SELECT 1 FROM staff_department existing
      WHERE existing.department_code = 'DEP_PARACLINICAL'
        AND existing.staff_id = sd.staff_id
  )
ON CONFLICT DO NOTHING;

DELETE FROM staff_department
WHERE department_code IN ('DEP_LABORATORY', 'DEP_RADIOLOGY')
  AND EXISTS (SELECT 1 FROM department WHERE department_code = 'DEP_PARACLINICAL');

-- 4. Deactivate legacy departments and delete them only if completely unreferenced
UPDATE department
SET is_active = FALSE
WHERE department_code IN ('DEP_LABORATORY', 'DEP_RADIOLOGY');

DELETE FROM department d
WHERE d.department_code IN ('DEP_LABORATORY', 'DEP_RADIOLOGY')
  AND NOT EXISTS (SELECT 1 FROM medical_staff s WHERE s.department_code = d.department_code)
  AND NOT EXISTS (SELECT 1 FROM staff_department sd WHERE sd.department_code = d.department_code)
  AND NOT EXISTS (SELECT 1 FROM bed b WHERE b.department_code = d.department_code)
  AND NOT EXISTS (SELECT 1 FROM inpatient_record ir WHERE ir.admitting_department_code = d.department_code)
  AND NOT EXISTS (SELECT 1 FROM medical_alert ma WHERE ma.department_code = d.department_code)
  AND NOT EXISTS (SELECT 1 FROM clinical_encounter ce WHERE ce.department_code = d.department_code)
  AND NOT EXISTS (SELECT 1 FROM queue_counter qc WHERE qc.department_code = d.department_code);
