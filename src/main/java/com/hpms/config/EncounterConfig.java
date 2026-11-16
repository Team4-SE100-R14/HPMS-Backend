package com.hpms.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled} for the reminder of Code Red identities and binds its settings. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(CodeRedProperties.class)
public class EncounterConfig {
}
