package com.hpms.config;

import com.hpms.controller.IdempotentResponses;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

/**
 * Cross-Origin Resource Sharing (CORS) configuration for HPMS backend.
 * Reads environment variables configured in application.yml.
 */
@Configuration
public class CorsConfig {

    @Value("${cors.allowed-origins:http://localhost:3000,http://localhost:5173,http://127.0.0.1:3000,http://127.0.0.1:5173}")
    private List<String> allowedOrigins = List.of(
            "http://localhost:3000",
            "http://localhost:5173",
            "http://127.0.0.1:3000",
            "http://127.0.0.1:5173"
    );

    @Value("${cors.allowed-headers:Origin,Content-Type,Accept,Authorization,X-Requested-With,Last-Event-ID,Idempotency-Key,Cache-Control}")
    private List<String> allowedHeaders = List.of(
            "Origin",
            "Content-Type",
            "Accept",
            "Authorization",
            "X-Requested-With",
            "Last-Event-ID",
            "Idempotency-Key",
            "Cache-Control"
    );

    @Value("${cors.allowed-methods:GET,POST,PUT,PATCH,DELETE,OPTIONS}")
    private List<String> allowedMethods = List.of(
            "GET",
            "POST",
            "PUT",
            "PATCH",
            "DELETE",
            "OPTIONS"
    );

    @Value("${cors.max-age:3600}")
    private Long maxAge = 3600L;

    @Value("${cors.allow-credentials:true}")
    private Boolean allowCredentials = true;

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(Boolean.TRUE.equals(allowCredentials));

        List<String> trimmedOrigins = allowedOrigins == null ? List.of() :
                allowedOrigins.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        List<String> trimmedHeaders = allowedHeaders == null ? List.of() :
                allowedHeaders.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        List<String> trimmedMethods = allowedMethods == null ? List.of() :
                allowedMethods.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();

        config.setAllowedOriginPatterns(trimmedOrigins);
        config.setAllowedHeaders(trimmedHeaders);
        config.setAllowedMethods(trimmedMethods);
        config.setMaxAge(maxAge);
        // headers a cross-origin page may read: Idempotent-Replayed tells a client its retry created nothing new
        config.setExposedHeaders(List.of(IdempotentResponses.HEADER_REPLAYED, "Content-Disposition", "X-Report-SHA256"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public CorsFilter corsFilter(CorsConfigurationSource corsConfigurationSource) {
        return new CorsFilter(corsConfigurationSource);
    }
}
