package com.hpms.controller.auth;

import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.auth.StreamTicketRequest;
import com.hpms.dto.response.auth.StreamTicketResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.security.ticket.StreamTicketService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hands out the one-time tickets that open an SSE stream with {@code ?ticket=}. A browser {@code EventSource} cannot
 * send the Bearer header, so the client first asks here (with its Bearer token), then opens the stream with the
 * ticket. A client that reads the stream with {@code fetch} can keep sending the Bearer header.
 */
@RestController
@RequestMapping("/api/v1/auth/stream-tickets")
public class StreamTicketController {

    private final StreamTicketService streamTicketService;

    public StreamTicketController(StreamTicketService streamTicketService) {
        this.streamTicketService = streamTicketService;
    }

    @PostMapping
    public ResponseEntity<BaseResponse<StreamTicketResponse>> issue(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody StreamTicketRequest request) {
        StreamTicketResponse ticket = streamTicketService.issue(jwt, request.stream());
        // a ticket is a credential: it must never be cached
        return NoStoreResponses.of(ResponseEntity.status(HttpStatus.CREATED))
                .body(BaseResponse.created("Đã cấp vé mở luồng", ticket));
    }
}
