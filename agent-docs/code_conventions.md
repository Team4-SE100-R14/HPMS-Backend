# Code Conventions - HPMS Backend

This document outlines the coding standards, architectural rules, and naming conventions for the **Hospital & Patient Management System (HPMS)** Spring Boot backend.

---

## 1. Architectural Layers & Separation of Concerns

Follow the standard Spring layered architecture (*kiến trúc phân lớp chuẩn*):

```
Controller Layer (REST Endpoints, HTTP Validation)
       ↓
Service Layer (Business Logic, Transactions, Clinical Rules)
       ↓
Repository Layer (Spring Data JPA, Database Queries)
       ↓
Database / Persistence
```

### Layer Responsibilities:
- **Controller (`com.hpms.controller`)**:
  - Responsible ONLY for routing HTTP requests, triggering input validation, and returning HTTP responses.
  - Must never contain business logic, direct database access, or transaction annotations.
  - Must accept and return **DTOs**, never JPA Entities.
- **Service (`com.hpms.service`)**:
  - Encapsulates business logic, data transformation, and transaction boundaries (`@Transactional`).
  - Performs cross-entity validation (e.g., ensuring a doctor cannot prescribe contraindicated medications).
- **Repository (`com.hpms.repository`)**:
  - Extends `JpaRepository` or `CrudRepository`.
  - Responsible solely for persistence and database queries.
- **DTO (`com.hpms.dto`)**:
  - Request and response payloads. Prefer Java `record` for immutable data carriers.
- **Entity (`com.hpms.entity`)**:
  - JPA entities mapped to database tables. Keep them encapsulated and protect internal state.

---

## 2. Naming Conventions

| Component | Convention | Example |
| :--- | :--- | :--- |
| **Package** | Lowercase, reverse-domain | `com.hpms.service.impl`, `com.hpms.dto.request` |
| **Controller** | PascalCase with `Controller` suffix | `HealthBookletController`, `PatientController` |
| **Service Interface** | PascalCase with `Service` suffix | `HealthBookletService`, `PatientService` |
| **Service Impl** | PascalCase with `ServiceImpl` suffix | `HealthBookletServiceImpl` |
| **Repository** | PascalCase with `Repository` suffix | `HealthBookletRepository`, `PatientRepository` |
| **Entity** | PascalCase singular noun | `Patient`, `HealthBooklet`, `Prescription` |
| **Request DTO** | PascalCase with `Request` suffix | `CreateHealthBookletRequest`, `UpdateVitalsRequest` |
| **Response DTO** | PascalCase with `Response` suffix | `HealthBookletResponse`, `PatientSummaryResponse` |
| **Exception** | PascalCase with `Exception` suffix | `PatientNotFoundException`, `InvalidVitalSignException` |
| **Constants** | UPPER_SNAKE_CASE | `DEFAULT_PAGE_SIZE`, `MAX_SYSTOLIC_PRESSURE` |

---

## 3. REST API & Controller Design

- **Endpoint Naming**: Plural nouns in kebab-case, prefixed by API versioning:
  - `GET /api/v1/patients`
  - `GET /api/v1/patients/{id}/health-booklet`
  - `POST /api/v1/health-booklets/{id}/vitals`
- **HTTP Methods & Status Codes**:
  - `GET`: Retrieve resource(s) → `200 OK` (or `404 Not Found`).
  - `POST`: Create a resource → `201 Created` with `Location` header or created DTO.
  - `PUT`: Full replacement of resource → `200 OK`.
  - `PATCH`: Partial update → `200 OK`.
  - `DELETE`: Remove resource → `204 No Content`.
- **Validation**:
  - Apply `@Valid` on all `@RequestBody` parameters.
  - Annotate DTO fields with `jakarta.validation` annotations (`@NotNull`, `@NotBlank`, `@Size`, `@Min`, `@Max`, `@Pattern`).

---

## 4. Service & Transaction Management

- **Transactional Annotations**:
  - For read-only operations, use `@Transactional(readOnly = true)` to optimize database performance and connection pooling.
  - For mutation operations (create, update, delete), use `@Transactional` to guarantee ACID consistency.
- **Fail Early**: Validate preconditions at the top of service methods and throw explicit domain exceptions.
- **No Blocking Calls in Transactions**: Never perform external HTTP requests, file I/O, or heavy messaging operations inside a database transaction.

---

## 5. DTOs & Mapping Rules

- **Entity Protection**: Never expose JPA Entities in controller return signatures (*tuyệt đối không trả entity trực tiếp ra ngoài client*). Doing so causes lazy-loading issues, circular reference serialization bugs, and leaks internal schema details.
- **Immutable DTOs**: Use Java `record` for request and response DTOs:
  ```java
  public record CreateHealthBookletRequest(
      @NotNull Long patientId,
      @NotBlank String bloodType,
      List<String> allergies
  ) {}
  ```
- **Mappers**: Keep mapping logic in dedicated mapper classes or MapStruct interfaces in `com.hpms.mapper`.

---

## 6. Exception Handling

- **Centralized Handling**: All exceptions must be caught and formatted through `@RestControllerAdvice` in `com.hpms.exception.GlobalExceptionHandler`.
- **Consistent Error Structure**: Return a standardized error payload with timestamp, status, error code, message, and path:
  ```json
  {
    "timestamp": "2026-09-18T16:25:00Z",
    "status": 404,
    "error": "Not Found",
    "message": "Health booklet with ID 42 was not found",
    "path": "/api/v1/health-booklets/42"
  }
  ```
- **Avoid Leaking Internals**: Never include database stack traces, SQL syntax details, or system paths in error responses.

---

## 7. Healthcare Data Privacy & Compliance (HIPAA / PII / PHI)

- **Confidentiality**: Patient health information (*dữ liệu sức khỏe bệnh nhân*) is highly sensitive.
- **Logging Rules**:
  - Never log raw patient identification numbers, medical histories, or contact numbers in `INFO` or `DEBUG` logs.
  - Log events using non-identifiable identifiers: `logger.info("Updated vitals for patient ID: {}", patientId);`.
- **Audit Trails (*Nhật ký kiểm toán*)**: Always capture who made changes, the timestamp, and the reason for changes to health booklet records.
