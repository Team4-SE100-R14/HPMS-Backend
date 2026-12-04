package com.hpms.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The starting thresholds and alerting policy of the SRS (REQ-REC-02, REQ-REC-04). The migration seeds them, but the
 * cleaner empties every table after each test, so a test that evaluates sheets writes them back first.
 */
public final class MonitoringConfigFixture {

    private MonitoringConfigFixture() {
    }

    public static void seed(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM vital_threshold_config");
        jdbc.update("INSERT INTO vital_threshold_config (parameter_name, red_low_max, yellow_low_max, yellow_high_min, "
                + "red_high_min) VALUES ('RESPIRATORY_RATE', 8, 11, 21, 25), ('SPO2', 91, 93, NULL, NULL), "
                + "('PULSE_RATE', 40, 50, 101, 131), ('SYSTOLIC_BP', 90, 100, 141, 220), "
                + "('DIASTOLIC_BP', 49, 59, 90, 120), ('TEMPERATURE', 35.0, 36.0, 38.1, 39.1)");
        jdbc.update("DELETE FROM monitoring_setting");
        jdbc.update("INSERT INTO monitoring_setting (setting_key, setting_value) VALUES "
                + "('YELLOW_PARAMETER_COUNT', 2), ('ALERT_SUPPRESSION_MINUTES', 15)");
    }
}
