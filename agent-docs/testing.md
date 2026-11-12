# Testing Guide - HPMS Backend

This document describes the testing strategy, frameworks, and best practices for the **Hospital & Patient Management System (HPMS)** backend.

---

## 1. Testing Pyramid & Strategy

We adopt a layered testing approach to ensure high test coverage and fast feedback loops (*vòng lặp phản hồi nhanh*):

```
       /  Integration Tests  \      (@SpringBootTest + Testcontainers: real PostgreSQL and Redis)
      /   Controller Slices   \     (@WebMvcTest: routing, JSON, validation, security rules)
     /        Unit Tests       \    (JUnit 5 + Mockito: services, utilities)
```

| Test Type | Where | Annotation / Tool | Needs Docker | Purpose |
| :--- | :--- | :--- | :--- | :--- |
| **Unit Test** | `service/**`, `util/**`, `config/**` | JUnit 5 + Mockito | No | Business logic, clinical rules and validation in isolation. |
| **Controller Slice** | `controller/**` | `@ControllerSliceTest` (`@WebMvcTest` + the real `SecurityConfig`) | No | Routing, status codes, JSON, `@Valid` constraints and who may call each route. Services are mocked. |
| **Integration** | `integration/**` | `AbstractIntegrationTest` (`@SpringBootTest` + Testcontainers) | **Yes** | Full flows over HTTP against the database and cache production uses. |

**A test that starts the whole application is an integration test and lives in `integration/`, never in `controller/`.**
`controller/**` holds only slice tests.

---

## 2. Core Libraries & Assertions

- **Test Runner**: JUnit 5 Jupiter (`org.junit.jupiter.api.*`).
- **Mocking**: Mockito (`org.mockito.*`).
- **Assertions**: AssertJ (`org.assertj.core.api.Assertions.assertThat`) for fluent, readable assertions.
- **Web Layer**: Spring MockMvc (`org.springframework.test.web.servlet.*`).

---

## 3. Writing Unit Tests (Service Layer)

Service tests should isolate business logic by mocking all external dependencies (repositories, external clients):

```java
@ExtendWith(MockitoExtension.class)
class HealthBookletServiceTest {

    @Mock
    private HealthBookletRepository repository;

    @Mock
    private PatientRepository patientRepository;

    @InjectMocks
    private HealthBookletServiceImpl service;

    @Test
    @DisplayName("Should successfully retrieve health booklet by patient ID")
    void shouldReturnHealthBookletWhenPatientExists() {
        // Given
        Long patientId = 1L;
        HealthBooklet mockBooklet = new HealthBooklet(patientId, "O+", List.of("Penicillin"));
        when(repository.findByPatientId(patientId)).thenReturn(Optional.of(mockBooklet));

        // When
        HealthBookletResponse response = service.getByPatientId(patientId);

        // Then
        assertThat(response).isNotNull();
        assertThat(response.bloodType()).isEqualTo("O+");
        verify(repository, times(1)).findByPatientId(patientId);
    }

    @Test
    @DisplayName("Should throw PatientNotFoundException when patient ID does not exist")
    void shouldThrowExceptionWhenPatientNotFound() {
        // Given
        Long nonExistentId = 999L;
        when(repository.findByPatientId(nonExistentId)).thenReturn(Optional.empty());

        // When / Then
        assertThatThrownBy(() -> service.getByPatientId(nonExistentId))
            .isInstanceOf(PatientNotFoundException.class)
            .hasMessageContaining("999");
    }
}
```

---

## 4. Writing Controller Slice Tests

Annotate the class with `@ControllerSliceTest(TheController.class)` (see `com.hpms.support`). It loads Spring MVC and the
real `SecurityConfig`, so URL rules and `@PreAuthorize` run as in production. Mock the controller's services with
`@MockitoBean` and authenticate with `TestTokens` (`access(role)`, `mfaPending()`, `passwordChangeOnly(role)`).
Assert only web-layer behaviour: status codes, JSON, validation (and that a rejected request never reaches the service),
headers such as `Cache-Control`, and which roles get 403 or 401. Business rules belong in service and integration tests.

```java
@ControllerSliceTest(PatientIntakeController.class)
class PatientIntakeControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientSearchService searchService;
    @MockitoBean private PatientRegistrationService registrationService;

    @Test
    @DisplayName("Search with malformed values should be a 400 and never reach the service")
    void searchValidation() throws Exception {
        mockMvc.perform(post("/api/v1/patients/search").with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"citizenId\":\"123\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(searchService);
    }
}
```

---

## 4a. Writing Integration Tests

Extend `com.hpms.integration.AbstractIntegrationTest` and put the class under `src/test/java/com/hpms/integration/`.

- **Real infrastructure, not H2.** The base class points the application at a PostgreSQL 16 container and a Redis 7
  container (Testcontainers). Flyway applies the real migrations and Hibernate only validates the schema, so
  constraints such as the `UNIQUE` blind-index columns behave as in production.
- **Containers start once per test run** and are shared by every integration test (`com.hpms.support.TestContainers`).
  Do not declare containers in a test class, and do not add per-class `@TestPropertySource` or `@MockitoBean` overrides
  unless needed: each distinct configuration costs a new Spring context.
- **Clean data for every test.** After each test `IntegrationTestCleaner` truncates every table (except Flyway's
  history) and flushes Redis on its own autocommit connection, outside any transaction. Tests therefore need no
  `@Transactional` rollback and must create their own data; nothing, including migration seed rows, survives.
  Reuse `IntegrationTestCleaner` anywhere else a reset is needed.
- Tests that cannot use the shared context (for example `DatabaseMigrationTest`, which migrates fresh databases)
  can use `TestContainers` directly.

---

## 5. Healthcare Domain Testing Guidelines

1. **Synthetic Data Only (*Chỉ sử dụng dữ liệu giả lập*)**: Never use real patient names, citizen identity numbers, or real health histories in unit tests.
2. **Boundary Value Testing for Vitals**:
   - Blood pressure: Test systolic values below minimum (e.g. < 40) and above extreme thresholds (e.g. > 250).
   - Heart rate: Test bradycardia (< 40 bpm) and extreme tachycardia (> 220 bpm) boundaries.
   - SpO2: Ensure percentage values are constrained strictly to `0 <= SpO2 <= 100`.
3. **Deterministic Timestamps**: Avoid `LocalDateTime.now()` directly in comparisons; use fixed clocks (`Clock.fixed(...)`) or flexible time matchers.

---

## 6. Test Execution Commands

Run all tests (Docker must be running: the integration tests start PostgreSQL and Redis containers):
```bash
./mvnw test
```

Run only the fast tests that need no Docker:
```bash
./mvnw test -Dtest='!com.hpms.integration.**'
```

Run a specific test class:
```bash
mvn test -Dtest=HealthBookletServiceTest
```

Run tests matching a pattern:
```bash
mvn test -Dtest=*ServiceTest
```

Skip tests during rapid packaging (development only):
```bash
mvn clean package -DskipTests
```
