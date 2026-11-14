# Folder Structure - HPMS Backend

This project is the Spring Boot backend for the **Hospital & Patient Management System (HPMS)** located in `Backend`.

```
Backend/
├── .mvn/wrapper/             → Maven wrapper binaries & configuration
├── agent-docs/               → Guidelines for agents and developers
│   ├── code_conventions.md   → Coding standards, naming conventions, and layer rules
│   └── testing.md            → Testing pyramid, Mockito/MockMvc patterns, commands
├── src/main/java/com/hpms/
│   ├── config/               → @Configuration, security, CORS, Swagger beans
│   ├── constant/             → Central constants (auth policy, audit values, Redis keys, property names, limits)
│   ├── controller/           → REST API controllers (@RestController), one sub-package per domain
│   │   ├── auth/             → Login, MFA, refresh, logout, password, recovery codes
│   │   ├── account/          → Staff and patient account management
│   │   └── patient/          → Patient data (unmask) and front-desk intake (search, detail, register)
│   ├── dto/
│   │   ├── request/          → Incoming request records with validation rules (auth/, account/, patient/)
│   │   └── response/         → Outgoing response records (common/, auth/, account/, patient/)
│   ├── entity/               → JPA Entities mapped to PostgreSQL/MySQL tables
│   ├── enums/                → Central enums (Role, AccountStatus, MfaStep, PiiField, ...)
│   ├── exception/            → Error-code enums, AppException & @RestControllerAdvice (see ERROR_CODES.md)
│   ├── mapper/               → Entity ↔ DTO mapping logic
│   ├── repository/           → Spring Data JPA repositories, mirroring entity/ (auth/, patient/, ...)
│   ├── service/              → Business logic, clinical rules, and transactions
│   │   ├── auth/             → Auth, session, password, recovery codes (interface here, impl/ beside it)
│   │   ├── account/          → Staff and patient accounts, code generation
│   │   ├── patient/          → Patient data services and the patient detail cache (cache/, impl/ beside it)
│   │   └── security/         → Cross-cutting security: audit/, token/, lockout/, mfa/, ratelimit/,
│   │                           notification/, password/, pii/ (each with impl/ for implementations)
│   ├── util/                 → Pure helper functions and unit calculators
│   ├── converter/            → JPA AttributeConverters (for example PiiStringConverter, which encrypts a column)
│   └── HpmsBackendApplication.java → Application entry point
├── src/main/resources/
│   └── application.yml       → Configuration properties (ports, actuator)
├── src/test/java/com/hpms/   → Test suites
│   ├── controller/           → @WebMvcTest controller slice tests (no Docker)
│   ├── service/, util/, ...  → Unit tests (Mockito)
│   ├── integration/          → Full-context tests on Testcontainers PostgreSQL and Redis (AbstractIntegrationTest)
│   └── support/              → Shared test helpers (containers, data cleaner, test tokens, slice annotation)
├── Dockerfile                → Multi-stage build and Temurin JRE runtime image
├── docker-compose.yml        → Local container orchestration
├── Makefile                  → Simple up/down management targets
├── pom.xml                   → Maven build descriptor & dependency management
└── AGENTS.md                 → Master guidance document for AI coding assistants
```
