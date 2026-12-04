package com.hpms.service.monitoring.rule;

import com.hpms.enums.VitalAssessment;
import com.hpms.enums.VitalLevel;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Applies the single-parameter rules to the classified parameters of a sheet. No aggregate score is computed.
 * When no rule applies the sheet is stable, unless a parameter was not measured: a missing value is never taken
 * as normal, so the sheet is reported as incomplete instead.
 */
@Component
public class RuleEngine {

    private final List<AlertRule> rules;

    public RuleEngine(List<AlertRule> rules) {
        this.rules = rules;
    }

    public Assessment assess(List<ParameterReading> readings) {
        for (AlertRule rule : rules) {
            var assessment = rule.evaluate(readings);
            if (assessment.isPresent()) {
                return assessment.get();
            }
        }
        boolean incomplete = readings.stream().anyMatch(reading -> reading.level() == VitalLevel.MISSING);
        return new Assessment(incomplete ? VitalAssessment.INCOMPLETE_VITAL_SIGNS : VitalAssessment.STABLE, List.of());
    }
}
