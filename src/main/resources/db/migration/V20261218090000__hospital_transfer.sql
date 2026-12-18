-- ==============================================================================
-- Migration V20261218090000: Transferring an outpatient to another hospital
-- ==============================================================================
--   The doctor of a visit signs a transfer form while the patient is still being treated; the visit stays open until
--   the patient has left:
--     * hospital_transfer holds the form; a visit has at most one form in effect (ISSUED);
--     * a signed form is never edited: it is either carried out (DEPARTED) or cancelled (CANCELLED), then it is final;
--     * a visit waiting for results may be closed directly when the patient leaves for another hospital.
-- ==============================================================================

CREATE TABLE hospital_transfer (
    transfer_id                VARCHAR(50)  PRIMARY KEY,
    encounter_id               VARCHAR(50)  NOT NULL,
    patient_id                 VARCHAR(50)  NOT NULL,
    status                     VARCHAR(20)  NOT NULL DEFAULT 'ISSUED',

    destination_name           VARCHAR(255) NOT NULL,
    destination_address        VARCHAR(500),
    destination_contact_name   VARCHAR(100),
    destination_contact_phone  VARCHAR(20),
    urgency                    VARCHAR(20)  NOT NULL,
    reason                     VARCHAR(30)  NOT NULL,
    consultation_opinion       TEXT,
    requested_by               VARCHAR(100),
    insurance_notice_confirmed BOOLEAN      NOT NULL DEFAULT FALSE,
    condition_at_transfer      TEXT         NOT NULL,
    treatment_plan             TEXT         NOT NULL,
    procedures_performed       TEXT,
    transport_means            VARCHAR(30)  NOT NULL,
    escort_name                VARCHAR(100),
    escort_title               VARCHAR(30),
    escort_qualification       VARCHAR(255),
    explained_to               VARCHAR(100) NOT NULL,
    insurance_validity         VARCHAR(30),
    valid_until                DATE,
    clinical_summary           JSONB        NOT NULL,
    signed_by                  VARCHAR(50)  NOT NULL,
    signed_at                  TIMESTAMP WITH TIME ZONE NOT NULL,
    idempotency_key            VARCHAR(64)  NOT NULL,
    request_fingerprint        VARCHAR(64)  NOT NULL,

    cancel_reason              VARCHAR(255),
    cancelled_by               VARCHAR(50),
    cancelled_at               TIMESTAMP WITH TIME ZONE,
    departed_at                TIMESTAMP WITH TIME ZONE,
    departure_confirmed_by     VARCHAR(50),
    final_condition            TEXT,
    equipment_confirmed        BOOLEAN,

    CONSTRAINT fk_transfer_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter (encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_patient FOREIGN KEY (patient_id) REFERENCES patient (patient_id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_signed_by FOREIGN KEY (signed_by) REFERENCES medical_staff (staff_id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_cancelled_by FOREIGN KEY (cancelled_by) REFERENCES medical_staff (staff_id) ON DELETE RESTRICT,
    CONSTRAINT fk_transfer_confirmed_by FOREIGN KEY (departure_confirmed_by) REFERENCES medical_staff (staff_id) ON DELETE RESTRICT,

    CONSTRAINT chk_transfer_status CHECK (status IN ('ISSUED', 'DEPARTED', 'CANCELLED')),
    CONSTRAINT chk_transfer_urgency CHECK (urgency IN ('EMERGENCY', 'NON_EMERGENCY')),
    CONSTRAINT chk_transfer_reason CHECK (reason IN ('PROFESSIONAL_LEVEL', 'BEYOND_CAPABILITY', 'PATIENT_REQUEST')),
    CONSTRAINT chk_transfer_transport CHECK (transport_means IN ('AMBULANCE', 'PRIVATE_VEHICLE')),
    CONSTRAINT chk_transfer_escort_title
        CHECK (escort_title IS NULL OR escort_title IN ('DOCTOR', 'ASSISTANT_DOCTOR', 'NURSE', 'MIDWIFE')),
    CONSTRAINT chk_transfer_validity
        CHECK (insurance_validity IS NULL OR insurance_validity IN ('TEN_WORKING_DAYS', 'ONE_YEAR')),
    CONSTRAINT chk_transfer_reason_details
        CHECK ((reason <> 'BEYOND_CAPABILITY' OR consultation_opinion IS NOT NULL)
           AND (reason <> 'PATIENT_REQUEST' OR requested_by IS NOT NULL)),
    CONSTRAINT chk_transfer_emergency_details
        CHECK (urgency <> 'EMERGENCY'
           OR (escort_name IS NOT NULL AND escort_title IS NOT NULL AND escort_qualification IS NOT NULL
               AND destination_contact_name IS NOT NULL AND destination_contact_phone IS NOT NULL)),
    -- cancelled_by stays empty when the 24-hour job cancels the form
    CONSTRAINT chk_transfer_cancelled_stamped
        CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL)
           AND (status = 'CANCELLED') = (cancel_reason IS NOT NULL)),
    CONSTRAINT chk_transfer_departed_stamped
        CHECK ((status = 'DEPARTED') = (departed_at IS NOT NULL)
           AND (status = 'DEPARTED') = (departure_confirmed_by IS NOT NULL))
);

CREATE UNIQUE INDEX uq_transfer_one_issued_per_encounter ON hospital_transfer (encounter_id) WHERE status = 'ISSUED';
CREATE UNIQUE INDEX uq_transfer_encounter_key ON hospital_transfer (encounter_id, idempotency_key);
CREATE INDEX idx_transfer_patient ON hospital_transfer (patient_id);

-- A form that is final is read-only, and one in effect only moves on: what was signed never changes.
CREATE FUNCTION keep_signed_transfer() RETURNS trigger AS $$
DECLARE
    lifecycle CONSTANT TEXT[] := ARRAY['status', 'cancel_reason', 'cancelled_by', 'cancelled_at', 'departed_at',
                                       'departure_confirmed_by', 'final_condition', 'equipment_confirmed'];
BEGIN
    IF OLD.status <> 'ISSUED' THEN
        RAISE EXCEPTION 'hospital_transfer % is % and read-only', OLD.transfer_id, OLD.status
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF (to_jsonb(NEW) - lifecycle) IS DISTINCT FROM (to_jsonb(OLD) - lifecycle) THEN
        RAISE EXCEPTION 'hospital_transfer % is signed: its content cannot change', OLD.transfer_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_transfer_keep_signed
    BEFORE UPDATE ON hospital_transfer
    FOR EACH ROW EXECUTE FUNCTION keep_signed_transfer();

-- The same rules as before, and one more way to COMPLETED: the patient leaves while results are still awaited.
CREATE OR REPLACE FUNCTION enforce_encounter_status_transition() RETURNS trigger AS $$
BEGIN
    IF NEW.status IS NOT DISTINCT FROM OLD.status THEN
        RETURN NEW;
    END IF;
    IF (OLD.status = 'WAITING'      AND NEW.status = 'IN_PROGRESS')
    OR (OLD.status = 'IN_PROGRESS'  AND NEW.status IN ('AWAITING_LAB', 'COMPLETED'))
    OR (OLD.status = 'AWAITING_LAB' AND NEW.status = 'IN_PROGRESS')
    OR (OLD.status = 'AWAITING_LAB' AND NEW.status = 'COMPLETED' AND NEW.disposition = 'TRANSFER_OUT')
    OR (NEW.status = 'COMPLETED'    AND NEW.closure_note = 'AUTO_LOCKED_24H_INACTIVITY') THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'clinical_encounter %: status cannot change from % to %', OLD.encounter_id, OLD.status, NEW.status
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$ LANGUAGE plpgsql;
