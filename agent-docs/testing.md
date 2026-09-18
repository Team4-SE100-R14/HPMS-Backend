# Testing Guide - HPMS Backend

This document describes the testing strategy, frameworks, and best practices for the **Hospital & Patient Management System (HPMS)** backend.

---

## 1. Testing Pyramid & Strategy

We adopt a layered testing approach to ensure high test coverage and fast feedback loops (*vòng lặp phản hồi nhanh*):

```
       /  End-to-End Tests  \       (@SpringBootTest - Full Context)
      /   Controller Tests   \      (@WebMvcTest - Slice testing)
     /    Repository Tests    \     (@DataJpaTest - DB Queries & Constraints)
    /        Unit Tests        \    (JUnit 5 + Mockito - Service logic)
```

| Test Type | Target Layer | Annotation / Tool | Speed | Purpose |
| :--- | :--- | :--- | :--- | :--- |
| **Unit Test** | Service, Utilities | JUnit 5 + Mockito | Fastest | Test business logic, clinical rules, and validation in isolation. |
| **Controller Slice** | Controller | `@WebMvcTest` + MockMvc | Fast | Verify endpoint routing, JSON serialization, and `@Valid` constraints. |
| **Data Slice** | Repository | `@DataJpaTest` | Medium | Test custom JPA queries, entity mappings, and database constraints. |
| **Integration** | E2E Flows | `@SpringBootTest` | Slower | Validate cross-layer integration and application bootstrap. |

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

## 4. Writing Controller Slice Tests (`@WebMvcTest`)

Test HTTP status codes, JSON payload binding, and validation without loading the full Spring container:

```java
@WebMvcTest(HealthBookletController.class)
class HealthBookletControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private HealthBookletService service;

    @Test
    @DisplayName("POST /api/v1/health-booklets returns 201 Created on valid request")
    void shouldCreateHealthBookletSuccessfully() throws Exception {
        CreateHealthBookletRequest request = new CreateHealthBookletRequest(1L, "A+", List.of());
        HealthBookletResponse response = new HealthBookletResponse(100L, 1L, "A+", List.of(), LocalDateTime.now());

        when(service.create(any())).thenReturn(response);

        mockMvc.perform(post("/api/v1/health-booklets")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(100L))
            .andExpect(jsonPath("$.bloodType").value("A+"));
    }

    @Test
    @DisplayName("POST /api/v1/health-booklets returns 400 Bad Request when validation fails")
    void shouldFailWhenRequiredFieldsAreMissing() throws Exception {
        CreateHealthBookletRequest invalidRequest = new CreateHealthBookletRequest(null, "", null);

        mockMvc.perform(post("/api/v1/health-booklets")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(invalidRequest)))
            .andExpect(status().isBadRequest());
    }
}
```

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

Run all tests:
```bash
mvn test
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
