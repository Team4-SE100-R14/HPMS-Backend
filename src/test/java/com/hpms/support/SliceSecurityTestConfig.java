package com.hpms.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * The resource-server configuration in {@code SecurityConfig} needs a {@link JwtDecoder}. Slice tests authenticate
 * with {@code SecurityMockMvcRequestPostProcessors.jwt()}, which skips decoding, so this one rejects every real
 * token: a slice test can never pass by accident because it sent a token.
 */
@TestConfiguration(proxyBeanMethods = false)
public class SliceSecurityTestConfig {

    @Bean
    JwtDecoder jwtDecoder() {
        return token -> {
            throw new BadJwtException("Slice tests authenticate with TestTokens, not real tokens");
        };
    }
}
