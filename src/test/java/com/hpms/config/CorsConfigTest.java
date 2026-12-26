package com.hpms.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import static org.assertj.core.api.Assertions.assertThat;

class CorsConfigTest {

    private final CorsConfig corsConfig = new CorsConfig();

    @Test
    @DisplayName("Should configure CORS configuration source and bean")
    void shouldConfigureCorsConfigurationSource() {
        CorsConfigurationSource source = corsConfig.corsConfigurationSource();
        assertThat(source).isNotNull();

        CorsConfiguration config = source.getCorsConfiguration(new org.springframework.mock.web.MockHttpServletRequest());
        assertThat(config).isNotNull();
        assertThat(config.getAllowCredentials()).isTrue();
        assertThat(config.getMaxAge()).isEqualTo(3600L);
        assertThat(config.getAllowedHeaders()).contains("Cache-Control", "Authorization", "Content-Type");
    }

    @Test
    @DisplayName("Should configure CorsFilter bean")
    void shouldConfigureCorsFilter() {
        CorsConfigurationSource source = corsConfig.corsConfigurationSource();
        CorsFilter filter = corsConfig.corsFilter(source);
        assertThat(filter).isNotNull();
    }
}

