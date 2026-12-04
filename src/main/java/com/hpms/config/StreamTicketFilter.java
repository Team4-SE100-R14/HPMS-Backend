package com.hpms.config;

import com.hpms.constant.AuthConstants;
import com.hpms.enums.StreamType;
import com.hpms.service.security.ticket.StreamTicketService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Signs a request in with {@code ?ticket=} on the SSE stream URLs, where the browser's {@code EventSource} cannot send
 * a Bearer header. It acts only on a GET to a stream URL that carries a ticket and no Authorization header, so a
 * Bearer token keeps working as before and a ticket does nothing anywhere else.
 *
 * <p>Created by {@link SecurityConfig}, not a bean: a bean would also be registered as a servlet filter that runs
 * outside the security chain.
 */
class StreamTicketFilter extends OncePerRequestFilter {

    private final StreamTicketService ticketService;
    private final AuthenticationEntryPoint rejection;
    private final RequestAttributeSecurityContextRepository contextRepository =
            new RequestAttributeSecurityContextRepository();

    StreamTicketFilter(StreamTicketService ticketService, AuthenticationEntryPoint rejection) {
        this.ticketService = ticketService;
        this.rejection = rejection;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"GET".equals(request.getMethod())
                || StreamType.ofPath(request.getRequestURI()).isEmpty()
                || request.getHeader(HttpHeaders.AUTHORIZATION) != null
                || request.getParameter(AuthConstants.STREAM_TICKET_PARAM) == null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        StreamType stream = StreamType.ofPath(request.getRequestURI()).orElseThrow();
        Optional<Jwt> token = ticketService.redeem(request.getParameter(AuthConstants.STREAM_TICKET_PARAM), stream);
        if (token.isEmpty()) {
            // one answer for every reason: the caller learns nothing about the ticket
            rejection.commence(request, response, new BadCredentialsException("Stream ticket rejected"));
            return;
        }
        Jwt jwt = token.get();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new JwtAuthenticationToken(jwt, SecurityConfig.authoritiesOf(jwt)));
        SecurityContextHolder.setContext(context);
        // the stream is finished by an async dispatch, which reads the context back from the request
        contextRepository.saveContext(context, request, response);
        chain.doFilter(request, response);
    }
}
