package com.hpms.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled}; used by the automatic lock of unsigned visits. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
