-- ==============================================================================
-- Migration V20261030210006: Inpatient Management & Hospital Bed Operations
-- ==============================================================================

-- Hospital Bed Master (Giường bệnh)
CREATE TABLE bed (
    bed_id          VARCHAR(50)  PRIMARY KEY,
    room_number     VARCHAR(50)  NOT NULL,
    department_code VARCHAR(50)  NOT NULL,
    bed_status      VARCHAR(30)  NOT NULL DEFAULT 'AVAILABLE',
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bed_dept FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE RESTRICT,
    CONSTRAINT chk_bed_status CHECK (bed_status IN ('AVAILABLE', 'OCCUPIED', 'PENDING_DISINFECTION', 'MAINTENANCE'))
);

-- Bed Status Audit History (Lịch sử trạng thái giường)
CREATE TABLE bed_status_history (
    bed_status_history_id VARCHAR(50) PRIMARY KEY,
    bed_id                VARCHAR(50) NOT NULL,
    old_status            VARCHAR(30),
    new_status            VARCHAR(30) NOT NULL,
    changed_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    changed_by_user_id    VARCHAR(50),
    reason                VARCHAR(255),
    CONSTRAINT fk_bed_status_bed FOREIGN KEY (bed_id) REFERENCES bed(bed_id) ON DELETE CASCADE,
    CONSTRAINT fk_bed_status_user FOREIGN KEY (changed_by_user_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL
);

-- Inpatient Medical Record (Bệnh án nội trú)
CREATE TABLE inpatient_record (
    inpatient_id              VARCHAR(50)  PRIMARY KEY,
    record_id                 VARCHAR(50)  NOT NULL,
    admission_date_time       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    discharge_date_time       TIMESTAMP WITH TIME ZONE,
    admitting_department_code VARCHAR(50)  NOT NULL,
    admission_diagnosis       VARCHAR(255) NOT NULL,
    status                    VARCHAR(30)  NOT NULL DEFAULT 'INITIALIZED',
    attending_doctor_id       VARCHAR(50)  NOT NULL,
    current_bed_id            VARCHAR(50),
    discharge_conclusion      TEXT,
    follow_up_instructions    TEXT,
    locked_at                 TIMESTAMP WITH TIME ZONE,
    icd10_code                VARCHAR(20),
    created_at                TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_inpatient_record_hr FOREIGN KEY (record_id) REFERENCES health_record(record_id) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_record_dept FOREIGN KEY (admitting_department_code) REFERENCES department(department_code) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_record_doctor FOREIGN KEY (attending_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_record_bed FOREIGN KEY (current_bed_id) REFERENCES bed(bed_id) ON DELETE SET NULL,
    CONSTRAINT fk_inpatient_record_icd FOREIGN KEY (icd10_code) REFERENCES icd10_diagnosis(icd10_code) ON DELETE SET NULL,
    CONSTRAINT chk_inpatient_status CHECK (status IN ('INITIALIZED', 'UNDER_TREATMENT', 'DISCHARGED')),
    CONSTRAINT chk_inpatient_discharge_time CHECK (discharge_date_time IS NULL OR discharge_date_time >= admission_date_time)
);

-- Bed Allocation & Transfer History (Lịch sử sử dụng và điều chuyển giường)
CREATE TABLE bed_usage_history (
    history_id     VARCHAR(50) PRIMARY KEY,
    inpatient_id   VARCHAR(50) NOT NULL,
    bed_id         VARCHAR(50) NOT NULL,
    start_time     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    end_time       TIMESTAMP WITH TIME ZONE,
    release_reason VARCHAR(50),
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bed_usage_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE CASCADE,
    CONSTRAINT fk_bed_usage_bed FOREIGN KEY (bed_id) REFERENCES bed(bed_id) ON DELETE RESTRICT,
    CONSTRAINT chk_bed_usage_reason CHECK (release_reason IS NULL OR release_reason IN ('DISCHARGE', 'DEPARTMENT_TRANSFER', 'BED_TRANSFER')),
    CONSTRAINT chk_bed_usage_duration CHECK (end_time IS NULL OR end_time >= start_time)
);

-- Inpatient Daily Progress Notes (Diễn biến bệnh án nội trú theo ca)
CREATE TABLE inpatient_progress_note (
    note_id            VARCHAR(50) PRIMARY KEY,
    inpatient_id       VARCHAR(50) NOT NULL,
    doctor_id          VARCHAR(50) NOT NULL,
    note_date_time     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    clinical_narrative TEXT        NOT NULL,
    care_instructions  TEXT,
    is_locked          BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_progress_note_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE CASCADE,
    CONSTRAINT fk_progress_note_doctor FOREIGN KEY (doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT
);

-- Indexes for Inpatient & Bed Operations
CREATE INDEX idx_bed_dept                ON bed(department_code);
CREATE INDEX idx_bed_status              ON bed(bed_status);
CREATE INDEX idx_bed_status_hist_bed     ON bed_status_history(bed_id);
CREATE INDEX idx_inpatient_record_hr     ON inpatient_record(record_id);
CREATE INDEX idx_inpatient_record_doctor ON inpatient_record(attending_doctor_id);
CREATE INDEX idx_inpatient_record_dept   ON inpatient_record(admitting_department_code);
CREATE INDEX idx_inpatient_record_bed    ON inpatient_record(current_bed_id);
CREATE INDEX idx_bed_usage_inpatient     ON bed_usage_history(inpatient_id);
CREATE INDEX idx_bed_usage_bed           ON bed_usage_history(bed_id);
CREATE INDEX idx_progress_note_inpatient ON inpatient_progress_note(inpatient_id);
