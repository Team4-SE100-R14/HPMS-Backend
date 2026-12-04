package com.hpms.service.monitoring.rule.impl;

import com.hpms.enums.VitalAssessment;
import com.hpms.enums.VitalLevel;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.monitoring.rule.AlertRule;
import com.hpms.service.monitoring.rule.Assessment;
import com.hpms.service.monitoring.rule.ParameterReading;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** R2: no Red and at least the configured number of Yellow parameters (two by default) is a yellow alert. */
@Component
@Order(2)
public class YellowParametersRule implements AlertRule {

    private final MonitoringConfigProvider config;

    public YellowParametersRule(MonitoringConfigProvider config) {
        this.config = config;
    }

    @Override
    public Optional<Assessment> evaluate(List<ParameterReading> readings) {
        List<ParameterReading> yellow = readings.stream()
                .filter(reading -> reading.level() == VitalLevel.YELLOW).toList();
        return yellow.size() >= config.yellowParameterCount()
                ? Optional.of(new Assessment(VitalAssessment.YELLOW_ALERT, yellow))
                : Optional.empty();
    }
}
