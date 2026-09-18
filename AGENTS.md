# AGENTS.md

## WHY

This repository is the backend service for the **Hospital & Patient Management System (HPMS)** — a high-performance, secure healthcare backend designed to power hospital workflows, clinical encounters, and the central digital health booklet (**"Sổ sức khỏe điện tử"**).

The service provides RESTful APIs for doctors, nurses, pharmacists, and hospital administrators to manage and access longitudinal patient records (*hồ sơ sức khỏe theo thời gian*).

### Core Goals:
- **Centralized Health Booklet ("Sổ sức khỏe điện tử")**: Reliable persistence, retrieval, and updates for patient medical history, allergies, vital signs, immunization records, clinical consultations, prescriptions, and lab results.
- **Clinical Data Integrity**: Deterministic business logic, transactional consistency, and strict boundary validation for medical data.
- **Auditability & Compliance (*Truy vết kiểm toán & Tuân thủ y tế*)**: Full audit logging for every read, write, and modification of sensitive medical records.

---

## Tech Stack

- **Language & Runtime**: Java 17+ (Java 25 LTS compatible).
- **Framework**: Spring Boot 4.x / 3.x (Spring Web MVC, Spring Boot Actuator).
- **Build Tool**: Apache Maven (`mvn` / `mvnw`).
- **Containerization**: Docker & Docker Compose.
- **Management**: Simple `Makefile` (`make up`, `make down`).

---

## WHAT

AI agents and developers working on this service should focus on:
1. **Health Booklet APIs ("Sổ sức khỏe điện tử")**:
   - **Patient Dossier (*Hồ sơ bệnh nhân*)**: Demographics, identification numbers (Mã bệnh nhân), blood type, emergency contacts.
   - **Vital Signs Records (*Chỉ số sinh tồn*)**: Heart rate, blood pressure (systolic/diastolic), SpO2, body temperature, respiratory rate, BMI.
   - **Consultations & Encounters (*Lịch sử khám bệnh & chẩn đoán*)**: Doctor diagnosis, ICD-10 coding, clinical notes.
   - **Allergies & Contraindications (*Dị ứng & Chống chỉ định*)**: Life-critical allergy tracking and drug interaction checks.
   - **Prescriptions & Pharmacy (*Đơn thuốc & Dược phẩm*)**: Medication dosages, instructions, intake schedules, refill status.
   - **Laboratory & Paraclinical Reports (*Kết quả xét nghiệm & Cận lâm sàng*)**: Reference ranges, qualitative/quantitative metrics.
2. **System Health & Ops**:
   - Actuator endpoints (`/actuator/health`, `/actuator/info`) for container orchestration health checks.

---

## HOW

### 1. Architectural Guidelines & Source Layout
Follow standard Spring Boot package organization under `src/main/java/com/hpms/`:

- `config/`: Application beans, CORS policies, security filters, and OpenAPI specifications.
- `controller/`: REST controllers exposing endpoints (e.g., `HealthBookletController`, `PatientController`).
- `dto/`: Data Transfer Objects for requests and responses with validation annotations (`@NotNull`, `@Valid`, `@Min`, `@Max`).
- `entity/`: Database entities mapping to hospital records (`Patient`, `HealthBooklet`, `MedicalRecord`, `Prescription`).
- `repository/`: Spring Data JPA interfaces for data access.
- `service/`: Business logic, transactional boundaries (`@Transactional`), and clinical validations.
- `exception/`: Centralized exception handling via `@RestControllerAdvice` returning standardized error payloads.
- `util/`: Helper functions, date-time converters, and medical metric calculation utilities.

### 2. Clinical Backend Principles & Defensive Coding
- **Strict Boundary Validation**: Always validate request payloads before processing using `jakarta.validation`. Reject physiological impossibilities (e.g., negative blood pressure or impossible body temperatures).
- **Audit Logging (*Ghi nhật ký kiểm toán*)**: Every change to a patient's health booklet or prescription must log who made the change, when, and the prior state. Medical notes must never be silently overwritten.
- **Safe Error Responses**: Never leak database exceptions, SQL queries, or internal stack traces in API responses. Return standardized error bodies (e.g., RFC 7807 Problem Details).
- **Zero Real Patient Data**: Never commit, log, or hardcode real Protected Health Information (PHI/PII). Use realistic synthetic data for testing.

### 3. Git Workflow, Commits, and PRs
- **Branch Hierarchy**:
  - `main`: Production-ready branch. Direct commits are forbidden.
  - `staging`: Pre-production team integration branch (*nhánh tích hợp tiền sản xuất*). All team feature PRs target `staging`.
  - `features/<task-id>` or `fixes/<task-id>`: Work branches created from `staging`. (There is NO `dev` branch).
- **Commit Format (Scope-based)**:
  - Format: `<type>(<scope>): <short description in imperative mood>`
  - Commits MUST use `<scope>`, not task-id (e.g., `feat(health-booklet): add vital signs endpoint`, `fix(patient): validate citizen ID format`).
- **Pull Request Convention (Task-ID based)**:
  - Format: `<type>(<TASK-ID>): <short description>` (e.g., `feat(TASK-105): implement health booklet CRUD API`).
  - PRs must target `staging`.

### 4. Verification & Operational Commands

```bash
# Verify code compiles and passes tests
mvn clean compile
mvn test

# Run the Spring Boot server directly
make up

# Stop the running server
make down
```

---

## Progressive Disclosure

Read further documentation in `agent-docs/` only when relevant to your current subtask:
- `agent-docs/code_conventions.md`: Layering responsibilities, naming rules, DTO patterns, transaction boundaries, and HIPAA/PHI data rules.
- `agent-docs/testing.md`: Testing pyramid, JUnit 5 + Mockito service tests, MockMvc controller slice tests, and clinical test practices.
