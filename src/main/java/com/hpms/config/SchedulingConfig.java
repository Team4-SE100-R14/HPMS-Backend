package com.hpms.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Switches on {@code @Scheduled} methods; today only the keep-alive line of the paraclinical event streams.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
