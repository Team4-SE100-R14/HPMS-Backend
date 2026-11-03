package com.hpms.config;

import com.hpms.service.security.RevokedSessionValidator;
import com.hpms.service.security.TokenRevocationStore;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.AuthConstants;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;

/**
 * Beans backing token signing, MFA secret encryption and time-dependent logic.
 * Fails fast on weak or default secrets so a misconfigured production node never starts.
 */
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AuthConfig {

    private static final int MIN_JWT_SECRET_BYTES = 32;

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public SecretKey jwtSigningKey(AuthProperties properties, Environment environment) {
        String secret = properties.jwtSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_JWT_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must be at least " + MIN_JWT_SECRET_BYTES + " bytes long");
        }
        rejectDevDefaultInProd(environment, AuthProperties.DEV_JWT_SECRET.equals(secret), "JWT_SECRET");
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    public AesGcmCipher mfaSecretCipher(AuthProperties properties, Environment environment) {
        String encoded = properties.mfaEncryptionKey();
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must be set (base64 of 32 bytes)");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(encoded.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must be valid base64", e);
        }
        rejectDevDefaultInProd(environment, AuthProperties.DEV_MFA_ENCRYPTION_KEY.equals(encoded.trim()),
                "MFA_ENCRYPTION_KEY");
        return new AesGcmCipher(keyBytes);
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSigningKey));
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSigningKey, TokenRevocationStore revocationStore) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSigningKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(AuthConstants.JWT_ISSUER),
                new RevokedSessionValidator(revocationStore)));
        return decoder;
    }

    private static void rejectDevDefaultInProd(Environment environment, boolean isDefault, String name) {
        if (isDefault && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException(name + " must be overridden when running with the prod profile");
        }
    }
}
