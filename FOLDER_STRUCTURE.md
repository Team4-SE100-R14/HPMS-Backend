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
│   ├── controller/           → REST API controllers (@RestController)
│   ├── dto/
│   │   ├── request/          → Incoming request records with validation rules
│   │   └── response/         → Outgoing response records
│   ├── entity/               → JPA Entities mapped to PostgreSQL/MySQL tables
│   ├── exception/            → Custom domain exceptions & @RestControllerAdvice
│   ├── mapper/               → Entity ↔ DTO mapping logic
│   ├── repository/           → Spring Data JPA repositories (extends JpaRepository)
│   ├── service/              → Business logic, clinical rules, and transactions
│   │   └── impl/             → Service implementations
│   ├── util/                 → Pure helper functions and unit calculators
│   └── HpmsBackendApplication.java → Application entry point
├── src/main/resources/
│   └── application.yml       → Configuration properties (ports, actuator)
├── src/test/java/com/hpms/   → Unit, slice, and integration test suites
├── Dockerfile                → Multi-stage build and Temurin JRE runtime image
├── docker-compose.yml        → Local container orchestration
├── Makefile                  → Simple up/down management targets
├── pom.xml                   → Maven build descriptor & dependency management
└── AGENTS.md                 → Master guidance document for AI coding assistants
```
