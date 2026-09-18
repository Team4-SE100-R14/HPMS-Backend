# Contributing Guide

## Code of Conduct

Be respectful, professional, and constructive in all discussions, reviews, and issue threads. Keep feedback focused on the code and system architecture, avoid personal attacks, and help create a welcoming environment for contributors of all backgrounds.

## How to Report a Bug

When reporting a bug, include a short description of the issue, the steps to reproduce it, the expected result, and the actual result. Please provide:
- HTTP method, endpoint URI, request headers, and request body payload.
- Expected HTTP status code and response payload vs. actual output.
- Relevant application logs, stack traces, or SQL exceptions (ensuring all sensitive patient health information - PHI/PII is strictly sanitized or omitted).
- Environment details (Java version, OS, local profile or Docker container setup).

## Local Development Setup

1. **Prerequisites**:
   - Install **Java 17+** (Java 25 LTS compatible). Verify with `java -version`.
   - Install **Apache Maven (3.9+)** or use the included Maven Wrapper (`./mvnw` / `mvnw.cmd`).
   - (Optional) Install **Docker** and **Docker Compose** for containerized workflows.
   - (Optional) Install **Make** for running `make up` and `make down`.
2. From the `Backend` folder, verify dependencies and compile the code:
   ```bash
   ./mvnw clean compile
   # or: mvn clean compile
   ```
3. Start the Spring Boot development server (default port `8080`):
   ```bash
   make up
   # or: ./mvnw spring-boot:run
   ```
   To stop the server:
   ```bash
   make down
   ```
4. Run automated tests to ensure everything works:
   ```bash
   ./mvnw test
   # or: mvn test
   ```
5. Run a full packaging build before opening a PR to confirm the project builds cleanly:
   ```bash
   ./mvnw clean package
   # or: mvn clean package
   ```

## Branching Strategy & Git Workflow

This project is built collaboratively by a team. We maintain a streamlined branch structure without a `dev` branch:

### 1. Branch Hierarchy
- **`main`**: Production-ready branch. Code here reflects the live production environment. Direct commits are forbidden. Only accepts release PRs from `staging`.
- **`staging`**: Staging / pre-production integration branch (*nhánh tích hợp tiền sản xuất*). All team members integrate their feature branches here for joint testing and QA. Direct commits are forbidden.
- **`features/<task-id>`**: Working branches created from `staging` to implement a specific task (e.g., `features/TASK-105`). For bug fixes, use `fixes/<task-id>` (e.g., `fixes/TASK-112`).

### 2. Workflow Steps
1. **Sync with staging**: Always start by pulling the latest code from `staging`:
   ```bash
   git checkout staging
   git pull origin staging
   ```
2. **Create your feature branch**:
   ```bash
   git checkout -b features/<task-id>
   # Example: git checkout -b features/TASK-105
   ```
3. **Commit your work**: Follow the commit convention using `<scope>` (see below).
4. **Push and create a PR**: Push your branch and open a Pull Request targeting the **`staging`** branch.
5. **Promotion to production**: Once changes are validated together on `staging`, a release PR merges `staging` into `main`.

---

## Commit Format (Scope-Based)

Commits must use **`<scope>`** (not task-id). Scopes describe the module, component, or area being modified:

`<type>(<scope>): <short summary>`

### Allowed Types:
- `feat`: A new feature or endpoint
- `fix`: A bug fix
- `refactor`: Code change that neither fixes a bug nor adds a feature
- `style`: Changes that do not affect code logic (formatting, white-space)
- `perf`: Code change that improves performance (e.g., query optimization, indexing)
- `chore`: Maintenance tasks, dependencies, tooling configuration, Docker/Makefile updates
- `docs`: Documentation updates only
- `test`: Adding or updating unit, slice, or integration tests

### Common Scopes:
- **Domain Modules**: `health-booklet`, `patient`, `vitals`, `consultation`, `allergy`, `prescription`, `lab`
- **Architectural Layers**: `controller`, `service`, `repository`, `dto`, `entity`, `exception`, `config`
- **Infrastructure / Cross-cutting**: `deps`, `docker`, `actuator`, `security`

### Examples:
- `feat(health-booklet): add vital signs recording endpoint`
- `fix(patient): validate citizen ID format before persistence`
- `refactor(service): streamline drug contraindication check logic`
- `chore(deps): update spring boot dependencies in pom.xml`
- `test(controller): add mockmvc slice tests for consultation endpoint`

Keep individual commits small, focused, and descriptive.

---

## Pull Request (PR) Convention (Task-ID Based)

Unlike commits, **Pull Request titles require the `<TASK-ID>`** to link work directly to project tracking boards.

### 1. PR Title Format
Follow this format for all PR titles:

`<type>(<TASK-ID>): <short description in imperative mood>`

**Examples:**
- `feat(TASK-105): implement health booklet CRUD API`
- `fix(TASK-112): handle null vitals gracefully in calculation`
- `refactor(TASK-115): extract allergy interaction validation into service`
- `chore(TASK-120): update docker compose configuration`

### 2. PR Target Branch Rule
- **Feature / Fix PRs** must always target **`staging`**.
- Only final release PRs target **`main`** from **`staging`**.

### 3. PR Description Template
Every PR must include a clear summary using this structure:

```markdown
### Description
Briefly explain the motivation, context, and what changed in the backend service.

### Related Task / Issue
Closes #<issue_number> or links to TASK-<id>.

### Type of Change
- [ ] Bug fix
- [ ] New feature
- [ ] Refactoring / Chore
- [ ] Performance improvement
- [ ] Documentation update

### How Has This Been Tested?
Steps or scenarios to verify the changes:
1. Run automated test suite: `./mvnw test`
2. Test endpoint `POST /api/v1/health-booklets` with payload `...`
3. Verify response status `201 Created` and JSON payload `...`

### Checklist
- [ ] My code follows the code conventions and layered architecture of this project.
- [ ] I have run `./mvnw clean compile` and verified the build succeeds without issues.
- [ ] I have run `./mvnw test` and all unit/slice tests pass.
- [ ] No real Protected Health Information (PHI/PII) is committed, logged, or exposed.
- [ ] JPA entities are never exposed directly in controller return signatures (DTO records used).
- [ ] Request parameters and DTOs include appropriate validation annotations (`@Valid`, `@NotNull`, etc.).
```

### 4. PR Guidelines & Review Policy
- **Target `staging`**: Double check the base branch of the PR is set to `staging`.
- **Atomic PRs**: Keep pull requests focused on a single responsibility (*tính nguyên tử - một PR chỉ nên giải quyết một mục tiêu duy nhất*).
- **Pre-flight Checks**: Ensure `./mvnw clean compile` and `./mvnw test` pass locally prior to submitting the PR.
- **Review & Approval**: Every PR requires at least one peer review approval before merging into `staging`.
- **Merge Strategy**: Use **Squash and Merge** (or **Rebase and Merge**) to keep the git history clean and linear.

---

## Code Style, Architecture, and Testing Requirements

- **Layered Architecture (*Kiến trúc phân lớp*)**:
  - Follow the strict Controller → Service → Repository flow.
  - Controllers handle routing, input validation (`@Valid`), and HTTP response codes.
  - Services encapsulate business logic, clinical rules, and transaction boundaries (`@Transactional` for state changes, `@Transactional(readOnly = true)` for queries).
  - Repositories handle database interactions via Spring Data JPA.
- **DTOs & Entity Protection**:
  - Use Java `record` for request and response DTOs.
  - Never expose JPA entities directly in controller responses (*tuyệt đối không trả entity trực tiếp ra ngoài client*) to avoid lazy-loading exceptions, circular references, and schema leakage.
- **Defensive Clinical Validation**:
  - Apply `jakarta.validation` annotations (`@NotNull`, `@NotBlank`, `@Min`, `@Max`, `@Pattern`) on all input DTOs.
  - Validate and reject physiological impossibilities (e.g., negative blood pressure, impossible SpO2 or body temperatures).
- **Centralized Exception Handling**:
  - All exceptions must be handled through `@RestControllerAdvice` in `GlobalExceptionHandler`.
  - Return standardized RFC 7807 problem details payloads without leaking database queries, SQL errors, or internal stack traces.
- **Healthcare Data Privacy & Security (HIPAA / PII / PHI)**:
  - **Zero Real Patient Data (*Không sử dụng dữ liệu bệnh nhân thật*)**: Always use synthetic, mock data for testing.
  - Never log patient personal identifiers, medical histories, or contact numbers in plain text.
- **Testing Guidelines**:
  - Write JUnit 5 + Mockito unit tests for service business logic (`*ServiceTest.java`).
  - Write MockMvc slice tests for REST controllers (`@WebMvcTest`).
  - Verify all tests pass with `./mvnw test` before submitting changes.
  - Refer to `agent-docs/code_conventions.md` and `agent-docs/testing.md` for detailed rules and patterns.
