# HPMS Database Seeds (*Dữ liệu mẫu khởi tạo*)

This directory stores manual and development database seed scripts (*kịch bản nạp dữ liệu mẫu*).
They are intentionally separated from production Flyway schema migrations (`db/migration/`) to give developers and operators complete control over when test credentials and baseline data are inserted.

---

## Directory Structure

```
src/main/resources/db/seed/
├── 01_seed_departments.sql     # Baseline hospital departments (5 representative departments from SRS)
├── 02_seed_role_accounts.sql   # Pre-configured user accounts & domain profiles for each role
└── README.md                   # Seed documentation & credentials reference
```

---

## Baseline Departments (SRS Specification)

Per the **Hospital & Patient Management System (HPMS) SRS (Page 5)**:
> *"Operational structure organized around 5 representative departments (Emergency, Outpatient Clinic, General Inpatient Ward, Laboratory, and Radiology)."*

| Department Code | Department Name | Department Type | Purpose / Scope |
|---|---|---|---|
| `DEP_EMERGENCY` | Emergency Department (*Khoa Cấp cứu*) | `EMERGENCY` | Triage intake, acute stabilization, urgent queue routing |
| `DEP_OUTPATIENT` | Outpatient Clinic (*Phòng khám Ngoại trú*) | `OUTPATIENT` | Ambulatory consultations, ICD-10 coding, CPOE e-prescribing |
| `DEP_INPATIENT` | General Inpatient Ward (*Khoa Nội trú*) | `INPATIENT` | Bed allocation, daily medical rounds, bedside vitals monitoring |
| `DEP_LABORATORY` | Laboratory Department (*Khoa Xét nghiệm*) | `PARACLINICAL` | Hematology, biochemistry, paraclinical order fulfillment |
| `DEP_RADIOLOGY` | Radiology Department (*Khoa Chẩn đoán hình ảnh*) | `PARACLINICAL` | X-Ray, CT/MRI key images, diagnostic radiology reports |

---

## Default Seeded Accounts & Roles

All seeded accounts share the default development password: **`Password@123`**  
*(BCrypt Hash: `$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.`)*

| Role | Username | Full Name | Associated Domain Entity | Assigned Department |
|---|---|---|---|---|
| **ADMIN** | `admin` | System Administrator | `medical_staff` (`stf_admin_001`) | Facility-wide (Unrestricted audit/admin clearance) |
| **DOCTOR** | `doctor_john` | Dr. Johnathan Doe, MD | `medical_staff` (`stf_doctor_001`) | `DEP_OUTPATIENT` (Outpatient Clinic) |
| **NURSE** | `nurse_mary` | Mary Smith, BSN RN | `medical_staff` (`stf_nurse_001`) | `DEP_EMERGENCY` (Emergency Department) |
| **PARACLINICAL_TECHNICIAN** | `tech_alex` | Alexander Chen, MLS | `medical_staff` (`stf_tech_001`) | `DEP_LABORATORY` (Laboratory Department) |
| **PATIENT** | `patient_david` | David Miller | `patient` (`pat_001`) + `health_record` (`rec_pat_001`) | N/A (Outpatient portal user) |

---

## How to Execute the Seeds

### 1. Using Docker Compose (Local Database Container)

```bash
# 1. Seed the 5 baseline departments
docker exec -i hpms-postgres psql -U postgres -d hpms < src/main/resources/db/seed/01_seed_departments.sql

# 2. Seed role accounts and staff/patient records
docker exec -i hpms-postgres psql -U postgres -d hpms < src/main/resources/db/seed/02_seed_role_accounts.sql
```

### 2. Using Local PostgreSQL Client (`psql`)

```bash
psql -h localhost -p 5432 -U postgres -d hpms -f src/main/resources/db/seed/01_seed_departments.sql
psql -h localhost -p 5432 -U postgres -d hpms -f src/main/resources/db/seed/02_seed_role_accounts.sql
```

### 3. Using Database GUI Tools (DBeaver, DataGrip, TablePlus, pgAdmin)

1. Connect to PostgreSQL (`localhost:5432`, user: `postgres`, db: `hpms`).
2. Open an SQL Editor.
3. Open and run `01_seed_departments.sql`.
4. Open and run `02_seed_role_accounts.sql`.
