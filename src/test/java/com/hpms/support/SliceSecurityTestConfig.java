package com.hpms.support;

import com.hpms.service.security.ticket.StreamTicketService;
import com.hpms.service.security.workstation.WorkstationLockGuard;
import org.mockito.Mockito;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * {@code SecurityConfig} also needs a {@link StreamTicketService} and a {@link WorkstationLockGuard} (mocks here,
 * so no session is locked unless a test replaces them with its own {@code @MockitoBean}).
 *
 * <p>The resource-server configuration in {@code SecurityConfig} needs a {@link JwtDecoder}. Slice tests authenticate
 * with {@code SecurityMockMvcRequestPostProcessors.jwt()}, which skips decoding, so this one rejects every real
 * token: a slice test can never pass by accident because it sent a token.
 */
@TestConfiguration(proxyBeanMethods = false)
public class SliceSecurityTestConfig {

    @Bean
    StreamTicketService streamTicketService() {
        return Mockito.mock(StreamTicketService.class);
    }

    @Bean
    WorkstationLockGuard workstationLockGuard() {
        return Mockito.mock(WorkstationLockGuard.class);
    }

    @Bean
    JwtDecoder jwtDecoder() {
        return token -> {
            throw new BadJwtException("Slice tests authenticate with TestTokens, not real tokens");
        };
    }
}
