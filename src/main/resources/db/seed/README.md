# HPMS Database Seeds (*Dữ liệu mẫu khởi tạo*)

This directory stores manual and development database seed scripts (*kịch bản nạp dữ liệu mẫu*).
They are intentionally separated from production Flyway schema migrations (`db/migration/`) to give developers and operators complete control over when test credentials and baseline data are inserted.

---

## Directory Structure

```
src/main/resources/db/seed/
├── 01_seed_departments.sql     # Baseline hospital departments (5 representative departments from SRS)
├── 02_seed_role_accounts.sql   # Pre-configured user accounts & domain profiles for each role
├── 03_seed_paraclinical_services.sql # Paraclinical service catalog (3 laboratory, 3 imaging)
├── 04_seed_icd10_diagnoses.sql # ICD-10 diagnostic catalog (664 three-character categories)
├── 05_seed_inpatient_demo.sql # Three inpatient admissions of the demo patient (2 discharged, 1 in treatment)
├── 06_seed_inpatient_fixtures.sql # Two admitted patients in beds of the inpatient ward (vital sign monitoring dev data)
├── 07_seed_medications.sql    # Standardized hospital formulary (50 essential medications with clean INN)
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
| **ADMIN** | `admin` | System Administrator | `medical_staff` (`NV-26-0001`) | Facility-wide (Unrestricted audit/admin clearance) |
| **DOCTOR** | `doctor_john` | Dr. Johnathan Doe, MD | `medical_staff` (`NV-26-0002`) | `DEP_OUTPATIENT` (Outpatient Clinic) |
| **NURSE** | `nurse_mary` | Mary Smith, BSN RN | `medical_staff` (`NV-26-0003`) | `DEP_EMERGENCY` (Emergency Department) |
| **PARACLINICAL_TECHNICIAN** | `tech_alex` | Alexander Chen, MLS | `medical_staff` (`NV-26-0004`) | `DEP_LABORATORY` (Laboratory Department) |
| **RECEPTIONIST** | `receptionist_emma` | Emma Watson | `medical_staff` (`NV-26-0005`) | `DEP_OUTPATIENT` (Front Desk / Intake) |
| **PATIENT** | `patient_david` | David Miller | `patient` (`BN-26-0001`) + `health_record` (`HSSK-26-0001`) | N/A (Outpatient portal user) |

---

## How to Execute the Seeds

### 1. Using Docker Compose (Local Database Container)

```bash
# 1. Seed the 5 baseline departments
docker exec -i hpms-postgres psql -U postgres -d hpms < src/main/resources/db/seed/01_seed_departments.sql

# 2. Seed role accounts and staff/patient records
docker exec -i hpms-postgres psql -U postgres -d hpms < src/main/resources/db/seed/02_seed_role_accounts.sql

# 3. Seed the ICD-10 diagnostic catalog (safe to run more than once)
docker exec -i hpms-postgres psql -U postgres -d hpms < src/main/resources/db/seed/04_seed_icd10_diagnoses.sql

# 4. Seed demo inpatient admissions for the patient portal (run after 01, 02 and 04; safe to run more than once)
docker exec -i hpms-postgres psql -U postgres -d hpms < src/main/resources/db/seed/05_seed_inpatient_demo.sql

# 5. Seed two patients under treatment in beds of the inpatient ward, for bedside vital sign monitoring (run after 01 and 02)
docker exec -i hpms-postgres psql -U postgres -d hpms < src/main/resources/db/seed/06_seed_inpatient_fixtures.sql
```

### 2. Using Local PostgreSQL Client (`psql`)

```bash
psql -h localhost -p 5432 -U postgres -d hpms -f src/main/resources/db/seed/01_seed_departments.sql
psql -h localhost -p 5432 -U postgres -d hpms -f src/main/resources/db/seed/02_seed_role_accounts.sql
psql -h localhost -p 5432 -U postgres -d hpms -f src/main/resources/db/seed/03_seed_paraclinical_services.sql
psql -h localhost -p 5432 -U postgres -d hpms -f src/main/resources/db/seed/04_seed_icd10_diagnoses.sql
psql -h localhost -p 5432 -U postgres -d hpms -f src/main/resources/db/seed/07_seed_medications.sql
```

### 3. Using Database GUI Tools (DBeaver, DataGrip, TablePlus, pgAdmin)

1. Connect to PostgreSQL (`localhost:5432`, user: `postgres`, db: `hpms`).
2. Open an SQL Editor.
3. Open and run `01_seed_departments.sql`.
4. Open and run `02_seed_role_accounts.sql`.

---

### 4. Executing Against AWS RDS (Direct on Backend EC2 Host / Method B)

Because Amazon RDS is deployed in private subnets with restricted security group ingress (`compute_security_group_id`), seeds and migrations can be executed directly from the Backend EC2 instance (`i-0dc9b3344db474312`) using AWS SSM:

```bash
# 1. Connect to Backend EC2 via AWS Systems Manager (SSM)
aws ssm start-session --target i-0dc9b3344db474312

# 2. Navigate to the database setup directory
cd /home/ec2-user/hpms-db

# 3. Execute the automated migration and seed runner
./run_db_setup.sh
```

Or trigger remotely via AWS SSM Run Command:
```bash
aws ssm send-command \
  --instance-ids "i-0dc9b3344db474312" \
  --document-name "AWS-RunShellScript" \
  --parameters 'commands=["cd /home/ec2-user/hpms-db && ./run_db_setup.sh"]' \
  --region ap-southeast-2
```

