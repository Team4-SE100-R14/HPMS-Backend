package com.hpms.integration.auth;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.support.InpatientFixture;
import com.hpms.support.InpatientFixture.Admission;
import com.hpms.support.MonitoringConfigFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A stream opened with {@code ?ticket=} instead of a Bearer header: a ticket is issued with the Bearer token, works
 * once, for one stream, and the stream then behaves exactly like a Bearer one. Real PostgreSQL and Redis.
 */
class StreamTicketIntegrationTest extends AbstractIntegrationTest {

    private static final String TICKETS = "/api/v1/auth/stream-tickets";
    private static final String ALERT_STREAM = "/api/v1/monitoring/alerts/stream";
    private static final String QUEUE_STREAM = "/api/v1/encounters/queue/stream";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private TokenRevocationStore revocationStore;
    @Autowired private MonitoringConfigProvider config;

    private final JsonMapper json = JsonMapper.builder().build();
    private InpatientFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new InpatientFixture(jdbc);
        MonitoringConfigFixture.seed(jdbc);
        config.refresh();
    }

    private String token(String role, String sessionId, String... wards) {
        return jwtTokenService.issueAccessToken(fixture.staff(role)[0], role, sessionId, List.of(wards));
    }

    private ResultActions requestTicket(String bearer, String stream) throws Exception {
        return mockMvc.perform(post(TICKETS).header("Authorization", "Bearer " + bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"stream\":\"" + stream + "\"}"));
    }

    private String ticket(String bearer, String stream) throws Exception {
        MvcResult result = requestTicket(bearer, stream).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store"))).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).at("/data/ticket").asString();
    }

    @Test
    @DisplayName("A ticket should open the alert stream once, then be refused")
    void ticketOpensTheAlertStreamOnce() throws Exception {
        String ticket = ticket(token("NURSE", "ses_" + UUID.randomUUID(), InpatientFixture.WARD), "ALERTS");

        mockMvc.perform(get(ALERT_STREAM).param("ticket", ticket)).andExpect(request().asyncStarted());
        mockMvc.perform(get(ALERT_STREAM).param("ticket", ticket)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A stream opened with a ticket should deliver the alerts of the wards in the token")
    void ticketStreamReceivesAlerts() throws Exception {
        Admission patient = fixture.admit("UNDER_TREATMENT");
        String bearer = token("NURSE", "ses_" + UUID.randomUUID(), InpatientFixture.WARD);
        MvcResult stream = mockMvc.perform(get(ALERT_STREAM).param("ticket", ticket(bearer, "ALERTS")))
                .andExpect(request().asyncStarted()).andReturn();

        mockMvc.perform(post("/api/v1/monitoring/vitals").header("Authorization", "Bearer " + bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inpatientId\":\"" + patient.inpatientId() + "\",\"measuredAt\":\""
                                + Instant.now().minusSeconds(60) + "\",\"pulseRate\":80,\"temperature\":37.0,"
                                + "\"systolicBp\":120,\"diastolicBp\":80,\"respiratoryRate\":16,\"spo2\":88}"))
                .andExpect(status().isCreated());

        assertThat(stream.getResponse().getContentAsString()).contains("event:CLINICAL_ALERT");
    }

    @Test
    @DisplayName("A ticket should open the queue stream, and keep the Referer from leaking the URL")
    void ticketOpensTheQueueStream() throws Exception {
        String ticket = ticket(token("RECEPTIONIST", "ses_" + UUID.randomUUID()), "ENCOUNTER_QUEUE");

        mockMvc.perform(get(QUEUE_STREAM).param("ticket", ticket))
                .andExpect(request().asyncStarted())
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    @Test
    @DisplayName("A doctor's ticket should open the paraclinical events once; a nurse should get no ticket")
    void ticketOpensTheParaclinicalEvents() throws Exception {
        String ticket = ticket(token("DOCTOR", "ses_" + UUID.randomUUID()), "PARACLINICAL_EVENTS");

        mockMvc.perform(get("/api/v1/paraclinical/events").param("ticket", ticket))
                .andExpect(request().asyncStarted());
        mockMvc.perform(get("/api/v1/paraclinical/events").param("ticket", ticket))
                .andExpect(status().isUnauthorized());
        requestTicket(token("NURSE", "ses_" + UUID.randomUUID(), InpatientFixture.WARD), "PARACLINICAL_EVENTS")
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("The Bearer header should still open both streams")
    void bearerStillWorks() throws Exception {
        mockMvc.perform(get(ALERT_STREAM).header("Authorization",
                "Bearer " + token("NURSE", "ses_" + UUID.randomUUID(), InpatientFixture.WARD)))
                .andExpect(request().asyncStarted());
        mockMvc.perform(get(QUEUE_STREAM).header("Authorization",
                "Bearer " + token("RECEPTIONIST", "ses_" + UUID.randomUUID())))
                .andExpect(request().asyncStarted());
    }

    @Test
    @DisplayName("A ticket for one stream should not open the other, and an unknown ticket should be refused")
    void ticketIsBoundToItsStream() throws Exception {
        String ticket = ticket(token("NURSE", "ses_" + UUID.randomUUID(), InpatientFixture.WARD), "ALERTS");

        mockMvc.perform(get(QUEUE_STREAM).param("ticket", ticket)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ALERT_STREAM).param("ticket", ticket)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ALERT_STREAM).param("ticket", "unknown")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A ticket should do nothing on any other URL")
    void ticketIsNotATokenElsewhere() throws Exception {
        String ticket = ticket(token("NURSE", "ses_" + UUID.randomUUID(), InpatientFixture.WARD), "ALERTS");

        mockMvc.perform(get("/api/v1/monitoring/alerts/unacknowledged").param("ticket", ticket))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("The ticket of a session revoked after it was issued should be refused")
    void revokedSession() throws Exception {
        String session = "ses_" + UUID.randomUUID();
        String ticket = ticket(token("NURSE", session, InpatientFixture.WARD), "ALERTS");
        revocationStore.revokeSession(session, Instant.now().plusSeconds(600));

        mockMvc.perform(get(ALERT_STREAM).param("ticket", ticket)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("No ticket should be issued for a stream the caller could not open")
    void noTicketForAForbiddenStream() throws Exception {
        requestTicket(token("RECEPTIONIST", "ses_" + UUID.randomUUID(), InpatientFixture.WARD), "ALERTS")
                .andExpect(status().isForbidden());
        requestTicket(token("NURSE", "ses_" + UUID.randomUUID()), "ALERTS").andExpect(status().isForbidden());
        mockMvc.perform(post(TICKETS).contentType(MediaType.APPLICATION_JSON).content("{\"stream\":\"ALERTS\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Redis should hold only a hash of the ticket, for no more than 30 seconds")
    void ticketIsStoredHashedAndExpires() throws Exception {
        String ticket = ticket(token("NURSE", "ses_" + UUID.randomUUID(), InpatientFixture.WARD), "ALERTS");

        Set<String> keys = redis.keys("hpms:stream-ticket:*");

        assertThat(keys).hasSize(1).noneMatch(key -> key.contains(ticket));
        assertThat(redis.getExpire(keys.iterator().next())).isBetween(1L, 30L);
    }
}
