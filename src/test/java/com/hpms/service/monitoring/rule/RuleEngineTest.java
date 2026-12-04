package com.hpms.service.monitoring.rule;

import com.hpms.enums.VitalAssessment;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.monitoring.rule.impl.RedParameterRule;
import com.hpms.service.monitoring.rule.impl.YellowParametersRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RuleEngineTest {

    private static final ThresholdBand SPO2 = band("91", "93", null, null);
    private static final ThresholdBand RESPIRATORY = band("8", "11", "21", "25");

    private final MonitoringConfigProvider config = mock(MonitoringConfigProvider.class);
    private final RuleEngine engine;

    RuleEngineTest() {
        when(config.yellowParameterCount()).thenReturn(2);
        engine = new RuleEngine(List.of(new RedParameterRule(), new YellowParametersRule(config)));
    }

    private static ThresholdBand band(String redLow, String yellowLow, String yellowHigh, String redHigh) {
        return new ThresholdBand(decimal(redLow), decimal(yellowLow), decimal(yellowHigh), decimal(redHigh));
    }

    private static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static ParameterReading reading(VitalParameter parameter, String value, VitalLevel level) {
        return new ParameterReading(parameter, decimal(value), level);
    }

    @ParameterizedTest(name = "SpO2 {0} is {1}")
    @CsvSource({"88,RED", "91,RED", "92,YELLOW", "93,YELLOW", "94,NORMAL", "100,NORMAL"})
    @DisplayName("SpO2 should be Red at 91 or below and Yellow at 92 and 93, with no upper limit")
    void classifiesSpo2(String value, VitalLevel expected) {
        assertThat(SPO2.classify(new BigDecimal(value))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "respiratory rate {0} is {1}")
    @CsvSource({"8,RED", "9,YELLOW", "11,YELLOW", "12,NORMAL", "20,NORMAL", "21,YELLOW", "24,YELLOW", "25,RED", "40,RED"})
    @DisplayName("A parameter with limits on both sides should be classified on both sides, bounds included")
    void classifiesBothSides(String value, VitalLevel expected) {
        assertThat(RESPIRATORY.classify(new BigDecimal(value))).isEqualTo(expected);
    }

    @Test
    @DisplayName("R1: one Red is a red alert whatever the other parameters are, and only the Red ones are its cause")
    void oneRedIsEnough() {
        Assessment assessment = engine.assess(List.of(
                reading(VitalParameter.SPO2, "90", VitalLevel.RED),
                reading(VitalParameter.PULSE_RATE, "105", VitalLevel.YELLOW),
                reading(VitalParameter.TEMPERATURE, "37.0", VitalLevel.NORMAL)));

        assertThat(assessment.verdict()).isEqualTo(VitalAssessment.RED_ALERT);
        assertThat(assessment.causes()).extracting(ParameterReading::parameter).containsExactly(VitalParameter.SPO2);
    }

    @Test
    @DisplayName("R2: two Yellow and no Red is a yellow alert")
    void twoYellow() {
        Assessment assessment = engine.assess(List.of(
                reading(VitalParameter.SPO2, "92", VitalLevel.YELLOW),
                reading(VitalParameter.RESPIRATORY_RATE, "22", VitalLevel.YELLOW),
                reading(VitalParameter.TEMPERATURE, "37.0", VitalLevel.NORMAL)));

        assertThat(assessment.verdict()).isEqualTo(VitalAssessment.YELLOW_ALERT);
        assertThat(assessment.causes()).hasSize(2);
    }

    @Test
    @DisplayName("One Yellow alone is not an alert; with every parameter measured the sheet is stable (R3)")
    void oneYellowIsStable() {
        Assessment assessment = engine.assess(List.of(
                reading(VitalParameter.SPO2, "92", VitalLevel.YELLOW),
                reading(VitalParameter.TEMPERATURE, "37.0", VitalLevel.NORMAL)));

        assertThat(assessment.verdict()).isEqualTo(VitalAssessment.STABLE);
        assertThat(assessment.causes()).isEmpty();
    }

    @Test
    @DisplayName("A parameter that was not measured is never normal: nothing breached but a gap is INCOMPLETE")
    void missingIsNeverNormal() {
        Assessment assessment = engine.assess(List.of(
                reading(VitalParameter.SPO2, "97", VitalLevel.NORMAL),
                reading(VitalParameter.PULSE_RATE, null, VitalLevel.MISSING)));

        assertThat(assessment.verdict()).isEqualTo(VitalAssessment.INCOMPLETE_VITAL_SIGNS);
    }

    @Test
    @DisplayName("A breach still raises an alert when other parameters are missing")
    void breachBeatsMissing() {
        Assessment assessment = engine.assess(List.of(
                reading(VitalParameter.SPO2, "88", VitalLevel.RED),
                reading(VitalParameter.PULSE_RATE, null, VitalLevel.MISSING)));

        assertThat(assessment.verdict()).isEqualTo(VitalAssessment.RED_ALERT);
    }

    @Test
    @DisplayName("The number of Yellow parameters that makes an alert follows the setting")
    void yellowCountIsConfigurable() {
        when(config.yellowParameterCount()).thenReturn(3);

        Assessment assessment = engine.assess(List.of(
                reading(VitalParameter.SPO2, "92", VitalLevel.YELLOW),
                reading(VitalParameter.RESPIRATORY_RATE, "22", VitalLevel.YELLOW)));

        assertThat(assessment.verdict()).isEqualTo(VitalAssessment.STABLE);
    }

    @Test
    @DisplayName("Temperature keeps its decimal when shown, the other values are whole numbers")
    void displayValue() {
        assertThat(reading(VitalParameter.TEMPERATURE, "39.0", VitalLevel.RED).displayValue()).isEqualTo("39.0");
        assertThat(reading(VitalParameter.SPO2, "90.0", VitalLevel.RED).displayValue()).isEqualTo("90");
        assertThat(reading(VitalParameter.SPO2, null, VitalLevel.MISSING).displayValue()).isNull();
    }
}
