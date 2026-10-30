# HPMS Database Seeds (*Dữ liệu mẫu khởi tạo*)

This directory stores manual and development database seed scripts (*kịch bản nạp dữ liệu mẫu*).
They are intentionally separated from production Flyway schema migrations (`db/migration/`) to give developers and operators complete control over when test credentials and baseline data are inserted.

---

## Directory Structure

```
src/main/resources/db/seed/
├── 01_seed_departments.sql     # Baseline hospital clinical & administrative departments
├── 02_seed_role_accounts.sql   # Pre-configured user accounts & domain profiles for each role
└── README.md                   # Seed documentation & credentials reference
```

---

## Default Seeded Accounts & Roles

All seeded accounts share the default development password: **`Password@123`**  
*(BCrypt Hash: `$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.`)*

| Role | Username | Full Name | Associated Domain Entity | Assigned Department |
|---|---|---|---|---|
| **ADMIN** | `admin` | System Administrator | `medical_staff` (`stf_admin_001`) | `DEP_ADMIN` |
| **DOCTOR** | `doctor_john` | Dr. Johnathan Doe, MD | `medical_staff` (`stf_doctor_001`) | `DEP_INTERNAL` |
| **NURSE** | `nurse_mary` | Mary Smith, BSN RN | `medical_staff` (`stf_nurse_001`) | `DEP_EMERGENCY` |
| **PARACLINICAL_TECHNICIAN** | `tech_alex` | Alexander Chen, MLS | `medical_staff` (`stf_tech_001`) | `DEP_LABORATORY` |
| **PATIENT** | `patient_david` | David Miller | `patient` (`pat_001`) + `health_record` (`rec_pat_001`) | N/A (Outpatient) |

---

## How to Execute the Seeds

### 1. Using Docker Compose (Local Database Container)

```bash
# 1. Seed departments first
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
