package com.hpms.config;

import com.hpms.enums.StreamType;
import com.hpms.service.security.ticket.StreamTicketService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StreamTicketFilterTest {

    private static final String ALERTS_URL = "/api/v1/monitoring/alerts/stream";

    private final StreamTicketService ticketService = mock(StreamTicketService.class);
    private final AuthenticationEntryPoint rejection = mock(AuthenticationEntryPoint.class);
    private final FilterChain chain = mock(FilterChain.class);
    private final StreamTicketFilter filter = new StreamTicketFilter(ticketService, rejection);

    @BeforeEach
    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static MockHttpServletRequest get(String uri, String ticket) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRequestURI(uri);
        if (ticket != null) {
            request.setParameter("ticket", ticket);
        }
        return request;
    }

    private static Jwt jwt() {
        return Jwt.withTokenValue("t").header("alg", "none").subject("usr_1")
                .claim("token_type", "access").claim("role", "NURSE")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    }

    @Test
    @DisplayName("A valid ticket on a stream URL should authenticate the request as the original user")
    void signsInWithATicket() throws Exception {
        when(ticketService.redeem("tkt", StreamType.ALERTS)).thenReturn(Optional.of(jwt()));
        MockHttpServletRequest request = get(ALERTS_URL, "tkt");

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        verify(chain).doFilter(any(), any());
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication.getPrincipal()).isInstanceOf(Jwt.class);
        assertThat(authentication.getAuthorities()).extracting(Object::toString)
                .containsExactlyInAnyOrder("TOKEN_ACCESS", "ROLE_NURSE");
    }

    @Test
    @DisplayName("A rejected ticket should be answered by the entry point and never reach the controller")
    void rejectsABadTicket() throws Exception {
        when(ticketService.redeem("bad", StreamType.ENCOUNTER_QUEUE)).thenReturn(Optional.empty());

        filter.doFilter(get("/api/v1/encounters/queue/stream", "bad"), new MockHttpServletResponse(), chain);

        verify(rejection).commence(any(), any(), any());
        verify(chain, never()).doFilter(any(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("It should do nothing for another URL, another method, no ticket, or a Bearer header")
    void actsOnlyOnStreamTickets() throws Exception {
        MockHttpServletRequest otherUrl = get("/api/v1/monitoring/alerts/unacknowledged", "tkt");
        MockHttpServletRequest post = get(ALERTS_URL, "tkt");
        post.setMethod("POST");
        MockHttpServletRequest noTicket = get(ALERTS_URL, null);
        MockHttpServletRequest bearer = get(ALERTS_URL, "tkt");
        bearer.addHeader("Authorization", "Bearer abc");

        for (MockHttpServletRequest request : new MockHttpServletRequest[]{otherUrl, post, noTicket, bearer}) {
            filter.doFilter(request, new MockHttpServletResponse(), chain);
        }

        verifyNoInteractions(ticketService, rejection);
        verify(chain, org.mockito.Mockito.times(4)).doFilter(any(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("The ticket should be redeemed for the stream of the URL")
    void redeemsForTheUrlStream() throws Exception {
        when(ticketService.redeem(eq("tkt"), eq(StreamType.ENCOUNTER_QUEUE))).thenReturn(Optional.empty());

        filter.doFilter(get("/api/v1/encounters/queue/stream", "tkt"), new MockHttpServletResponse(), chain);

        verify(ticketService).redeem("tkt", StreamType.ENCOUNTER_QUEUE);
    }
}
