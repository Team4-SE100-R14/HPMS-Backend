package com.hpms.service.monitoring.rule.impl;

import com.hpms.enums.VitalAssessment;
import com.hpms.enums.VitalLevel;
import com.hpms.service.monitoring.rule.AlertRule;
import com.hpms.service.monitoring.rule.Assessment;
import com.hpms.service.monitoring.rule.ParameterReading;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** R1: one Red parameter is enough for a red alert, however the other parameters are. */
@Component
@Order(1)
public class RedParameterRule implements AlertRule {

    @Override
    public Optional<Assessment> evaluate(List<ParameterReading> readings) {
        List<ParameterReading> red = readings.stream().filter(reading -> reading.level() == VitalLevel.RED).toList();
        return red.isEmpty() ? Optional.empty() : Optional.of(new Assessment(VitalAssessment.RED_ALERT, red));
    }
}
