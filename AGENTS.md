# AGENTS.md

## WHY

This repository is the backend service for the **Hospital & Patient Management System (HPMS)** — a high-performance, secure healthcare platform (*nền tảng công nghệ y tế hiệu năng cao*).

> **Core Mission Statement:**  
> *"HPMS là phần mềm chuyên môn y tế tập trung vào việc số hóa và tự động hóa toàn bộ quy trình quản lý hồ sơ sức khỏe, khám chữa bệnh, theo dõi sinh hiệu thời gian thực và phát cảnh báo y tế khẩn cấp. Bệnh nhân được hỗ trợ qua Web để đặt lịch khám, tra cứu kết quả và quản lý sổ sức khỏe cá nhân."*  
> *(HPMS focuses on digitizing and automating the complete lifecycle of health records management, medical examinations and treatments, real-time vital signs monitoring, and emergency medical alerting, while empowering patients via a web portal to book appointments, look up results, and manage their personal health booklet).*

### Core Goals:
- **Comprehensive Healthcare Digitization (*Số hóa & Tự động hóa toàn diện quy trình y tế*)**: Provide robust, transactional REST APIs automating patient records, clinical encounters, diagnostic evaluations, medical prescriptions, and paraclinical lab orders.
- **Real-Time Vital Signs & Emergency Alerting Engine (*Theo dõi sinh hiệu thời gian thực & Bộ máy cảnh báo khẩn cấp*)**: Ingest high-frequency physiological vitals and evaluate them against clinical safety thresholds to instantly dispatch emergency medical alerts for critical condition declines (e.g., acute hypoxia, arrhythmia, hypertensive crisis).
- **Patient Web Services (*Dịch vụ hỗ trợ bệnh nhân qua Web*)**: Expose secure, authenticated web endpoints for outpatient appointment scheduling (*đặt lịch khám*), examination and lab results retrieval (*tra cứu kết quả*), and longitudinal personal health booklet management (**"Sổ sức khỏe cá nhân"**).
- **Clinical Data Integrity & Defensive Validation**: Ensure deterministic business logic, ACID transactional guarantees, and strict boundary validation preventing physiological impossibilities or drug interaction conflicts.
- **Auditability & Regulatory Compliance (*Truy vết kiểm toán & Tuân thủ y tế*)**: Comprehensive audit trails capturing actor ID, timestamp, prior state, and action details for every access or modification of sensitive medical records (HIPAA / PHI / PII).

---

## Tech Stack

- **Language & Runtime**: Java 17+ (Java 25 LTS compatible).
- **Framework**: Spring Boot 4.x / 3.x (Spring Web MVC, Spring Boot Actuator).
- **Build Tool**: Apache Maven (`mvn` / `mvnw`).
- **Containerization**: Docker & Docker Compose.
- **Management**: Simple `Makefile` (`make up`, `make down`).

---

## WHAT

AI agents and backend developers working on this service should focus on:

### 1. Medical Examination & Clinical Treatment APIs (*Khám chữa bệnh & Quy trình lâm sàng*)
- **Clinical Consultations & Encounters (*Lịch sử khám bệnh & Chẩn đoán*)**:
  - Outpatient and inpatient encounter tracking, doctor diagnostic notes, ICD-10 coding, clinical impressions, and treatment plans.
- **Prescriptions & Pharmacy (*Kê đơn & Dược phẩm*)**:
  - Medication dosing, intake schedules, refill management, and life-critical drug-allergy / drug-drug interaction cross-checks.
- **Laboratory & Paraclinical Reports (*Kết quả xét nghiệm & Cận lâm sàng*)**:
  - Diagnostic test panels, reference ranges, quantitative/qualitative metrics, and abnormal flag determinations.

### 2. Real-Time Vital Signs Ingestion & Emergency Alerting (*Theo dõi sinh hiệu thời gian thực & Cảnh báo khẩn cấp*)
- **Telemetry Ingestion (*Thu nhận dữ liệu sinh hiệu*)**:
  - Time-series persistence and streaming for heart rate (nhịp tim), systolic/diastolic blood pressure (huyết áp), SpO2 (độ bão hòa oxy trong máu), body temperature (nhiệt độ cơ thể), and respiratory rate (nhịp thở).
- **Emergency Medical Alert Engine (*Bộ máy phát cảnh báo y tế khẩn cấp*)**:
  - Automated threshold breach detection and emergency alert creation for acute medical conditions (e.g., severe bradycardia/tachycardia, hypertensive crisis, acute desaturation).

### 3. Patient Web Portal APIs (*APIs hỗ trợ bệnh nhân qua Web*)
- **Online Appointment Booking Service (*Dịch vụ đặt lịch khám trực tuyến*)**:
  - Doctor and department availability scheduling, conflict-free time slot reservations, appointment confirmation, rescheduling, and cancellation workflows.
- **Results Lookup Service (*Dịch vụ tra cứu kết quả*)**:
  - Secure patient endpoints for inspecting completed examination summaries, diagnostic imaging, and laboratory test results.
- **Personal Health Booklet Management (*Quản lý sổ sức khỏe cá nhân*)**:
  - Patient-accessible digital health booklet views, vaccination history, recorded allergies, and emergency contact profiles with role-appropriate data redaction.

### 4. System Health & Operations
- Actuator endpoints (`/actuator/health`, `/actuator/info`) for container health probes and system readiness checks.

---

## HOW

### 1. Architectural Guidelines & Source Layout
Follow standard Spring Boot package organization under `src/main/java/com/hpms/`:

- `config/`: Application beans, security filters, CORS configurations, and OpenAPI specifications.
- `controller/`: REST controllers handling HTTP routing, status codes, and input validation:
  - Clinical: `ConsultationController`, `VitalSignsController`, `EmergencyAlertController`, `PrescriptionController`.
  - Patient Web: `AppointmentBookingController`, `ResultsLookupController`, `HealthBookletController`.
- `dto/`: Data Transfer Objects for requests and responses (prefer Java `record`):
  - `dto/request/`: Validated input payloads (`@NotNull`, `@Valid`, `@Min`, `@Max`).
  - `dto/response/`: Immutable output projections.
- `entity/`: JPA entities mapped to database tables (`Patient`, `HealthBooklet`, `Encounter`, `VitalSign`, `Appointment`, `Prescription`, `MedicalAlert`).
- `repository/`: Spring Data JPA repositories with optimized queries.
- `service/`: Business logic, transactional boundaries (`@Transactional`), clinical validation, and alert triggers:
  - Organised by domain (`service/auth`, `service/account`, `service/patient`, `service/security/*`): the interface sits in the domain package and `impl/` beside it holds the implementation classes.
- `enums/`: Central enums (`Role`, `AccountStatus`, ...). `constant/`: Central constants (audit values, Redis keys, property names, limits). Do not declare either inside a service or DTO. See `agent-docs/code_conventions.md`.
- `exception/`: Centralized exception handling via `@RestControllerAdvice` returning RFC 7807 problem details.
- `util/`: Helper functions, date-time formatters, and medical metric calculation utilities.

### 2. Clinical Backend Principles & Defensive Coding
- **Strict Boundary Validation**: Always validate request payloads before processing using `jakarta.validation`. Reject physiological impossibilities (e.g., negative blood pressure or impossible body temperatures).
- **Audit Logging (*Ghi nhật ký kiểm toán*)**: Every change to a patient's health booklet, appointment, or clinical treatment must log who made the change, when, and the prior state. Medical notes must never be silently overwritten.
- **Entity Protection**: Never expose JPA Entities directly in controller return signatures (*tuyệt đối không trả entity trực tiếp ra ngoài client*). Doing so causes lazy-loading issues, circular serialization bugs, and leaks internal schema details.
- **Safe Error Responses**: Never leak database exceptions, SQL queries, or internal stack traces in API responses. Return standardized error bodies.
- **Zero Real Patient Data**: Never commit, log, or hardcode real Protected Health Information (PHI/PII). Use realistic synthetic data for testing.

### 3. Git Workflow, Commits, and PRs
- **Branch Hierarchy**:
  - `main`: Production-ready branch. Direct commits are forbidden.
  - `staging`: Pre-production team integration branch (*nhánh tích hợp tiền sản xuất*). All team feature PRs target `staging`.
  - `features/<task-id>` or `fixes/<task-id>`: Work branches created from `staging`. (There is NO `dev` branch).
- **Commit Format (Scope-based)**:
  - Format: `<type>(<scope>): <short description in imperative mood>`
  - Commits MUST use `<scope>`, not task-id (e.g., `feat(alert): add critical hypoxia emergency trigger`, `fix(appointment): prevent double booking on slot`).
- **Pull Request Convention (Task-ID based)**:
  - Format: `<type>(<TASK-ID>): <short description>` (e.g., `feat(TASK-105): implement patient appointment booking API`).
  - PRs must target `staging`.

### 4. Verification & Operational Commands

```bash
# Verify code compiles and passes tests
./mvnw clean compile
./mvnw test

# Run the Spring Boot server directly
make up
# or: ./mvnw spring-boot:run

# Stop the running server
make down
```

---

## Progressive Disclosure

Read further documentation in `agent-docs/` only when relevant to your current subtask:
- `agent-docs/code_conventions.md`: Layering responsibilities, naming rules, DTO patterns, transaction boundaries, and HIPAA/PHI data rules.
- `agent-docs/testing.md`: Testing pyramid, JUnit 5 + Mockito service tests, MockMvc controller slice tests, and clinical test practices.
