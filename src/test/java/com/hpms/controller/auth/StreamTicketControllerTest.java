package com.hpms.controller.auth;

import com.hpms.dto.response.auth.StreamTicketResponse;
import com.hpms.enums.Role;
import com.hpms.enums.StreamType;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.security.ticket.StreamTicketService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(StreamTicketController.class)
class StreamTicketControllerTest {

    private static final String URL = "/api/v1/auth/stream-tickets";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private StreamTicketService ticketService;

    @Test
    @DisplayName("Should answer 201 with the ticket and never let it be cached")
    void issuesATicket() throws Exception {
        when(ticketService.issue(any(), eq(StreamType.ALERTS))).thenReturn(new StreamTicketResponse("tkt", 30));

        mockMvc.perform(post(URL).with(TestTokens.access(Role.NURSE, "W1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stream\":\"ALERTS\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.data.ticket").value("tkt"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(30));
    }

    @Test
    @DisplayName("Should answer 403 when the service refuses the stream")
    void refusedStream() throws Exception {
        when(ticketService.issue(any(), eq(StreamType.ALERTS))).thenThrow(new AppException(SystemErrorCode.FORBIDDEN));

        mockMvc.perform(post(URL).with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stream\":\"ALERTS\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Should answer 400 for a missing or unknown stream")
    void badBody() throws Exception {
        for (String body : new String[]{"{}", "{\"stream\":\"PARACLINICAL\"}"}) {
            mockMvc.perform(post(URL).with(TestTokens.access(Role.NURSE, "W1"))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(ticketService);
    }

    @Test
    @DisplayName("Should answer 401 without a token and refuse a token that must only change the password")
    void needsAFullAccessToken() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"stream\":\"ALERTS\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(URL).with(TestTokens.passwordChangeOnly(Role.NURSE))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stream\":\"ALERTS\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ticketService);
    }
}
