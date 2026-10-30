-- ==============================================================================
-- Migration V20261030210002: Identity, Access Management (IAM) & Personnel
-- ==============================================================================

-- User Authentication Account (Tài khoản người dùng hệ thống)
CREATE TABLE user_account (
    user_id                 VARCHAR(50)  PRIMARY KEY,
    username                VARCHAR(50)  NOT NULL UNIQUE,
    password_hash           VARCHAR(255) NOT NULL,
    role                    VARCHAR(50)  NOT NULL,
    is_active               BOOLEAN      NOT NULL DEFAULT TRUE,
    mfa_enabled             BOOLEAN      NOT NULL DEFAULT TRUE,
    mfa_enrolled            BOOLEAN      NOT NULL DEFAULT FALSE,
    mfa_secret_encrypted    VARCHAR(255),
    last_login_at           TIMESTAMP WITH TIME ZONE,
    recovery_code_remaining INT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_user_account_role CHECK (role IN ('NURSE', 'DOCTOR', 'PARACLINICAL_TECHNICIAN', 'ADMIN', 'PATIENT'))
);

-- User Active Session (Phiên đăng nhập người dùng)
CREATE TABLE session (
    id            VARCHAR(50) PRIMARY KEY,
    user_id       VARCHAR(50) NOT NULL,
    refresh_token VARCHAR(500) NOT NULL,
    access_token  TEXT,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expired_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    revoke_at     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_session_user FOREIGN KEY (user_id) REFERENCES user_account(user_id) ON DELETE CASCADE
);

-- Multi-Factor Authentication Recovery Backup Codes (Mã sao lưu MFA)
CREATE TABLE mfa_recovery_code (
    recovery_code_id VARCHAR(50)  PRIMARY KEY,
    user_id          VARCHAR(50)  NOT NULL,
    code_hash        VARCHAR(255) NOT NULL,
    is_used          BOOLEAN      NOT NULL DEFAULT FALSE,
    used_at          TIMESTAMP WITH TIME ZONE,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_mfa_recovery_user FOREIGN KEY (user_id) REFERENCES user_account(user_id) ON DELETE CASCADE
);

-- Medical Personnel Master (Nhân viên y tế)
CREATE TABLE medical_staff (
    staff_id            VARCHAR(50)  PRIMARY KEY,
    account_id          VARCHAR(50),
    full_name           VARCHAR(100) NOT NULL,
    date_of_birth       DATE         NOT NULL,
    gender              VARCHAR(10)  NOT NULL,
    citizen_id          VARCHAR(12)  UNIQUE,
    phone_number        VARCHAR(15)  NOT NULL,
    address             VARCHAR(255) NOT NULL,
    role                VARCHAR(50)  NOT NULL,
    department_code     VARCHAR(50),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_staff_account FOREIGN KEY (account_id) REFERENCES user_account(user_id) ON DELETE SET NULL,
    CONSTRAINT fk_medical_staff_dept FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE SET NULL,
    CONSTRAINT chk_medical_staff_gender CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT chk_medical_staff_role CHECK (role IN ('NURSE', 'DOCTOR', 'PARACLINICAL TECHNICIAN', 'PARACLINICAL_TECHNICIAN', 'ADMIN'))
);

-- Staff Department Assignment Cross-Reference (Phân bổ phòng ban nhân sự)
CREATE TABLE staff_department (
    id              VARCHAR(50) PRIMARY KEY,
    department_code VARCHAR(50) NOT NULL,
    staff_id        VARCHAR(50) NOT NULL,
    CONSTRAINT fk_staff_dept_dept FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE CASCADE,
    CONSTRAINT fk_staff_dept_staff FOREIGN KEY (staff_id) REFERENCES medical_staff(staff_id) ON DELETE CASCADE
);

-- Patient Master Demographics (Bệnh nhân)
CREATE TABLE patient (
    patient_id              VARCHAR(50)  PRIMARY KEY,
    full_name               VARCHAR(100) NOT NULL,
    date_of_birth           DATE         NOT NULL,
    gender                  VARCHAR(10)  NOT NULL,
    citizen_id              VARCHAR(12)  UNIQUE,
    phone_number            VARCHAR(15)  NOT NULL,
    address                 VARCHAR(255) NOT NULL,
    health_insurance_number VARCHAR(20)  UNIQUE,
    emergency_contact_name  VARCHAR(100) NOT NULL,
    emergency_contact_phone VARCHAR(15)  NOT NULL,
    registration_date       DATE         NOT NULL DEFAULT CURRENT_DATE,
    user_id                 VARCHAR(50),
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_patient_user FOREIGN KEY (user_id) REFERENCES user_account(user_id) ON DELETE SET NULL,
    CONSTRAINT chk_patient_gender CHECK (gender IN ('MALE', 'FEMALE', 'OTHER'))
);

-- Indexes for Security & IAM
CREATE INDEX idx_user_account_username ON user_account(username);
CREATE INDEX idx_user_account_role     ON user_account(role);
CREATE INDEX idx_session_user_id       ON session(user_id);
CREATE INDEX idx_mfa_recovery_user_id  ON mfa_recovery_code(user_id);
CREATE INDEX idx_medical_staff_account ON medical_staff(account_id);
CREATE INDEX idx_medical_staff_role    ON medical_staff(role);
CREATE INDEX idx_medical_staff_dept    ON medical_staff(department_code);
CREATE INDEX idx_staff_dept_staff      ON staff_department(staff_id);
CREATE INDEX idx_staff_dept_dept       ON staff_department(department_code);
CREATE INDEX idx_patient_citizen_id    ON patient(citizen_id);
CREATE INDEX idx_patient_insurance     ON patient(health_insurance_number);
CREATE INDEX idx_patient_user_id       ON patient(user_id);
