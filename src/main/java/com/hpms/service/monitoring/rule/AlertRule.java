package com.hpms.service.monitoring.rule;

import java.util.List;
import java.util.Optional;

/**
 * One rule of the engine (Strategy Pattern, REQ-REC-03). Rules are tried in their {@code @Order}; the first one that
 * applies decides the verdict, so a more severe rule goes first.
 */
public interface AlertRule {

    Optional<Assessment> evaluate(List<ParameterReading> readings);
}
