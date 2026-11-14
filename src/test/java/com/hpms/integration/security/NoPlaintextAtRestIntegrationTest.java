package com.hpms.integration.security;

import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.UserAccount;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.token.JwtTokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The guard against PII being written to the database in the clear (SEC-PRIV-01): it registers a patient and creates
 * and edits a staff member through the real API with recognisable values, then reads every column of every table
 * straight from PostgreSQL and looks for any of them, in full or in the partly hidden form shown on screen.
 *
 * <p>Not PII, and so allowed to be stored as written: names (also the emergency contact's), date of birth and gender.
 */
class NoPlaintextAtRestIntegrationTest extends AbstractIntegrationTest {

    // Fixed digits so the masked forms are easy to spell out in the assertions
    private final String citizenId = "079" + digits(6) + "123";
    private final String phone = "090" + digits(4) + "567";
    private final String emergencyPhone = "091" + digits(4) + "999";
    private final String insurance = "DN" + digits(12);
    private final String patientAddress = "Số 12 Đường Tuyệt Mật " + digits(5) + ", Quận 3";
    private final String staffAddress = "Căn hộ kín " + digits(5) + ", Phường Riêng Tư";
    private final String staffAddressAfterEdit = "Nhà mới bí mật " + digits(5) + ", Thủ Đức";
    private final String staffCitizenId = "001" + digits(6) + "456";
    private final String staffPhone = "093" + digits(4) + "789";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private DepartmentRepository departmentRepository;

    @Test
    @DisplayName("No PII is readable anywhere in the database after registering a patient and managing a staff member")
    void noPlaintextPiiInAnyTable() throws Exception {
        String receptionist = token("RECEPTIONIST");
        String admin = token("ADMIN");
        String department = "DEP_T_" + UUID.randomUUID().toString().substring(0, 8);
        departmentRepository.save(Department.builder().departmentCode(department).departmentName("Test")
                .departmentType("OUTPATIENT").build());

        mockMvc.perform(bearer(post("/api/v1/patients"), receptionist).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nguyễn Văn Kín\",\"dateOfBirth\":\"1990-05-17\",\"gender\":\"MALE\","
                                + "\"phoneNumber\":\"" + phone + "\",\"emergencyContactName\":\"Lê Thị Kín\","
                                + "\"emergencyContactPhone\":\"" + emergencyPhone + "\",\"citizenId\":\"" + citizenId
                                + "\",\"healthInsuranceNumber\":\"" + insurance + "\",\"address\":\"" + patientAddress
                                + "\"}"))
                .andExpect(status().isCreated());

        String created = mockMvc.perform(bearer(post("/api/v1/admin/staff-accounts"), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Trần Bác Sĩ\",\"dateOfBirth\":\"1985-03-02\",\"gender\":\"FEMALE\","
                                + "\"phoneNumber\":\"" + staffPhone + "\",\"citizenId\":\"" + staffCitizenId
                                + "\",\"address\":\"" + staffAddress + "\",\"role\":\"DOCTOR\","
                                + "\"departmentCodes\":[\"" + department + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.account.address").value(staffAddress))
                .andReturn().getResponse().getContentAsString();
        String staffId = com.jayway.jsonpath.JsonPath.read(created, "$.data.account.staffId");

        mockMvc.perform(bearer(patch("/api/v1/admin/staff-accounts/" + staffId), admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"address\":\"" + staffAddressAfterEdit + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.address").value(staffAddressAfterEdit));

        List<String> secrets = List.of(citizenId, phone, emergencyPhone, insurance, patientAddress, staffAddress,
                staffAddressAfterEdit, staffCitizenId, staffPhone,
                // what the screen shows: first three and last three digits
                masked(citizenId), masked(phone), masked(emergencyPhone), masked(staffCitizenId), masked(staffPhone),
                // any recognisable digit run, wherever it ends up (JSON, partial copies)
                citizenId.substring(3, 9), phone.substring(3, 7), staffCitizenId.substring(3, 9));

        List<String> leaks = new ArrayList<>();
        for (String table : tables()) {
            for (Map<String, Object> row : jdbc.queryForList("SELECT * FROM \"" + table + "\"")) {
                row.forEach((column, value) -> {
                    String text = String.valueOf(value);
                    for (String secret : secrets) {
                        if (text.contains(secret)) {
                            leaks.add(table + "." + column + " contains \"" + secret + "\"");
                        }
                    }
                });
            }
        }
        assertThat(leaks).as("PII found in the clear in the database").isEmpty();
    }

    private List<String> tables() {
        return jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = current_schema() "
                + "AND tablename <> 'flyway_schema_history'", String.class);
    }

    private static String masked(String value) {
        return value.substring(0, 3) + "x".repeat(value.length() - 6) + value.substring(value.length() - 3);
    }

    private MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private String token(String role) {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
        return jwtTokenService.issueAccessToken(user.getUserId(), role, "ses_" + UUID.randomUUID(), List.of());
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < length; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }
}
