package com.hpms.config;

import com.hpms.service.prescription.rxcheck.RxCheckProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers {@link RxCheckProperties} for Spring Boot configuration property binding.
 */
@Configuration
@EnableConfigurationProperties(RxCheckProperties.class)
public class RxCheckConfig {
}
