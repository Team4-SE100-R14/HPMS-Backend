package com.hpms.config;

import com.hpms.service.analytics.AiReportProperties;
import com.hpms.service.analytics.AiReportStorageProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers {@link AiReportProperties} for the monthly AI report workflow (UC-REPORT-07). */
@Configuration
@EnableConfigurationProperties({AiReportProperties.class, AiReportStorageProperties.class})
public class AiReportConfig {
}
