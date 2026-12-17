package com.hpms.config;

import com.hpms.service.analytics.ExtractProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers {@link ExtractProperties} for the analytics extraction endpoint used by the AWS data lake. */
@Configuration
@EnableConfigurationProperties(ExtractProperties.class)
public class ExtractConfig {
}
