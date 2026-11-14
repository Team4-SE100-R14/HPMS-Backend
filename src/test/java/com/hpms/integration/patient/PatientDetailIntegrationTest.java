package com.hpms.integration.patient;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.UserAccount;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.patient.cache.PatientDetailCache;
import com.hpms.service.security.token.JwtTokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The patient detail with its cache-aside, against real PostgreSQL and a real Redis.
 */
class PatientDetailIntegrationTest extends AbstractIntegrationTest {

    private final String citizenId = "079" + digits(9);
    private final String phone = "090" + digits(7);
    private final String emergencyPhone = "091" + digits(7);

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PatientDetailCache cache;

    @Test
    @DisplayName("The detail is masked, uncacheable by clients, and holds nothing protected at rest")
    void returnsMaskedDetail() throws Exception {
        String token = token("RECEPTIONIST");
        String patientId = registerPatient(token);

        String body = detail(token, patientId)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.patientId").value(patientId))
                .andExpect(jsonPath("$.data.healthRecordId").value(org.hamcrest.Matchers.startsWith("HSSK-")))
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn Test"))
                .andExpect(jsonPath("$.data.dateOfBirth").value("1990-05-17"))
                .andExpect(jsonPath("$.data.citizenIdMasked").value(masked(citizenId)))
                .andExpect(jsonPath("$.data.phoneNumberMasked").value(masked(phone)))
                .andExpect(jsonPath("$.data.emergencyContactName").value("Lê Thị C"))
                .andExpect(jsonPath("$.data.emergencyContactPhoneMasked").value(masked(emergencyPhone)))
                .andExpect(jsonPath("$.data.address").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(citizenId, phone, emergencyPhone, "24 Riverside");
    }

    @Test
    @DisplayName("The first read fills the cache with masked data only and the second is served from it")
    void secondReadComesFromTheCache() throws Exception {
        String token = token("RECEPTIONIST");
        String patientId = registerPatient(token);
        String key = "hpms:patient-detail:" + patientId;
        assertThat(redis.hasKey(key)).isFalse();

        detail(token, patientId).andExpect(status().isOk());

        String cached = redis.opsForValue().get(key);
        assertThat(cached).isNotNull().contains(masked(citizenId)).contains(masked(phone))
                .doesNotContain(citizenId, phone, emergencyPhone, "24 Riverside");
        assertThat(redis.getExpire(key)).isBetween(1L, 300L);

        // Changing the row behind the cache shows which copy is served
        jdbc.update("UPDATE patient SET full_name = 'Changed In Database' WHERE patient_id = ?", patientId);
        detail(token, patientId).andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn Test"));

        cache.evict(patientId);
        detail(token, patientId).andExpect(jsonPath("$.data.fullName").value("Changed In Database"));
    }

    @Test
    @DisplayName("Every read is audited, from the database or from the cache")
    void everyReadIsAudited() throws Exception {
        UserAccount actor = account("RECEPTIONIST");
        String token = tokenFor(actor);
        String patientId = registerPatient(token);

        detail(token, patientId).andExpect(status().isOk());
        detail(token, patientId).andExpect(status().isOk());

        List<SystemAuditLog> views = auditLogRepository.findAll().stream()
                .filter(entry -> "VIEW".equals(entry.getActionType()) && patientId.equals(entry.getTargetId()))
                .toList();
        assertThat(views).hasSize(2).allSatisfy(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getActor().getUserId()).isEqualTo(actor.getUserId());
            assertThat(entry.getChangeDiff()).doesNotContain(citizenId, phone);
        });
        assertThat(views).extracting(entry -> entry.getChangeDiff().replace(" ", ""))
                .anyMatch(diff -> diff.contains("\"source\":\"database\""))
                .anyMatch(diff -> diff.contains("\"source\":\"cache\""));
    }

    @Test
    @DisplayName("An unknown patient is a 404, is not cached and the attempt is audited")
    void unknownPatient() throws Exception {
        String token = token("RECEPTIONIST");

        detail(token, "BN-26-9999").andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("PAT_001"));

        assertThat(redis.hasKey("hpms:patient-detail:BN-26-9999")).isFalse();
        assertThat(auditLogRepository.findAll()).anySatisfy(entry -> {
            assertThat(entry.getTargetId()).isEqualTo("BN-26-9999");
            assertThat(entry.getOutcome()).isEqualTo("FAILURE");
        });
    }

    @Test
    @DisplayName("A very long code is refused without breaking the audit trail")
    void veryLongCode() throws Exception {
        detail(token("RECEPTIONIST"), "BN-" + "9".repeat(200)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Only receptionists may read a patient")
    void otherRolesAreForbidden() throws Exception {
        String patientId = registerPatient(token("RECEPTIONIST"));

        for (String role : new String[] {"ADMIN", "DOCTOR", "NURSE", "PARACLINICAL_TECHNICIAN", "PATIENT"}) {
            detail(token(role), patientId).andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/patients/" + patientId)).andExpect(status().isUnauthorized());
    }

    private String registerPatient(String token) throws Exception {
        String body = "{\"fullName\":\"Nguyễn Văn Test\",\"dateOfBirth\":\"1990-05-17\",\"gender\":\"MALE\","
                + "\"phoneNumber\":\"" + phone + "\",\"emergencyContactName\":\"Lê Thị C\","
                + "\"emergencyContactPhone\":\"" + emergencyPhone + "\",\"citizenId\":\"" + citizenId + "\","
                + "\"address\":\"24 Riverside Avenue\"}";
        String response = mockMvc.perform(post("/api/v1/patients").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(response, "$.data.patient.patientId");
    }

    private ResultActions detail(String token, String patientId) throws Exception {
        return mockMvc.perform(get("/api/v1/patients/" + patientId).header("Authorization", "Bearer " + token));
    }

    private UserAccount account(String role) {
        return userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(true).build());
    }

    private String tokenFor(UserAccount user) {
        return jwtTokenService.issueAccessToken(user.getUserId(), user.getRole(), "ses_" + UUID.randomUUID(), List.of());
    }

    private String token(String role) {
        return tokenFor(account(role));
    }

    private static String masked(String value) {
        return value.substring(0, 3) + "x".repeat(value.length() - 6) + value.substring(value.length() - 3);
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < length; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }
}
