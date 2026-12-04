package com.hpms.service.monitoring.rule;

import com.hpms.enums.VitalAssessment;

import java.util.List;

/** The verdict on a sheet and the readings that caused it (empty for a stable or incomplete sheet). */
public record Assessment(VitalAssessment verdict, List<ParameterReading> causes) {
}
