package com.hpms.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Switches on {@code @Scheduled} methods: the keep-alive lines of the event streams and the auto-lock of
 * overdue visits.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
