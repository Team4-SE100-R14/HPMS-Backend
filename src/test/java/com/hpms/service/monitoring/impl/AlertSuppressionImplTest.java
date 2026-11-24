package com.hpms.service.monitoring.impl;

import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.VitalParameterResultRepository;
import com.hpms.service.monitoring.AlertCooldownStore;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AlertSuppressionImplTest {

    private static final String INPATIENT = "inp_1";
    private static final Instant NOW = Instant.parse("2026-11-24T03:00:00Z");

    private final AlertCooldownStore store = mock(AlertCooldownStore.class);
    private final MonitoringConfigProvider config = mock(MonitoringConfigProvider.class);
    private final MedicalAlertParameterRepository alertParameters = mock(MedicalAlertParameterRepository.class);
    private final VitalParameterResultRepository results = mock(VitalParameterResultRepository.class);
    private AlertSuppressionImpl suppression;

    @BeforeEach
    void setUp() {
        when(config.suppressionWindow()).thenReturn(Duration.ofMinutes(15));
        suppression = new AlertSuppressionImpl(store, config, alertParameters, results, new MutableClock(NOW));
    }

    @Test
    @DisplayName("A free cooldown should be taken for the window and the parameter admitted")
    void admitsAndTakesTheCooldown() {
        when(store.acquire(INPATIENT, VitalParameter.PULSE_RATE, VitalLevel.RED, Duration.ofMinutes(15)))
                .thenReturn(true);

        assertThat(suppression.admit(INPATIENT, VitalParameter.PULSE_RATE, VitalLevel.RED)).isTrue();
    }

    @Test
    @DisplayName("A running cooldown of the same level should suppress the parameter")
    void suppressesWhileRunning() {
        when(store.acquire(any(), any(), any(), any())).thenReturn(false);

        assertThat(suppression.admit(INPATIENT, VitalParameter.PULSE_RATE, VitalLevel.RED)).isFalse();
    }

    @Test
    @DisplayName("A Yellow should be suppressed while a Red of the same parameter is cooling down, without taking a cooldown")
    void yellowAfterRedIsSuppressed() {
        when(store.isActive(INPATIENT, VitalParameter.PULSE_RATE, VitalLevel.RED)).thenReturn(true);

        assertThat(suppression.admit(INPATIENT, VitalParameter.PULSE_RATE, VitalLevel.YELLOW)).isFalse();
        verify(store, never()).acquire(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A Red should not look at the Yellow cooldown: getting worse bypasses it")
    void redIgnoresYellow() {
        when(store.acquire(INPATIENT, VitalParameter.SPO2, VitalLevel.RED, Duration.ofMinutes(15))).thenReturn(true);

        assertThat(suppression.admit(INPATIENT, VitalParameter.SPO2, VitalLevel.RED)).isTrue();
        verify(store, never()).isActive(any(), any(), any());
    }

    @Test
    @DisplayName("Without Redis, a parameter alerted inside the window should be suppressed from the database")
    void fallbackSuppressesRecentAlert() {
        when(store.acquire(any(), any(), any(), any())).thenThrow(new IllegalStateException("redis down"));
        when(alertParameters.lastAlertedSince(eq(INPATIENT), eq("SPO2"), anyCollection(), eq(NOW.minus(Duration.ofMinutes(15)))))
                .thenReturn(NOW.minus(Duration.ofMinutes(5)));

        assertThat(suppression.admit(INPATIENT, VitalParameter.SPO2, VitalLevel.RED)).isFalse();
    }

    @Test
    @DisplayName("Without Redis, a parameter with no alert in the window should be admitted")
    void fallbackAdmitsWithoutRecentAlert() {
        when(store.acquire(any(), any(), any(), any())).thenThrow(new IllegalStateException("redis down"));

        assertThat(suppression.admit(INPATIENT, VitalParameter.SPO2, VitalLevel.RED)).isTrue();
    }

    @Test
    @DisplayName("Without Redis, a return to normal after the last alert should lift the cooldown")
    void fallbackHonoursNormalisation() {
        Instant lastAlert = NOW.minus(Duration.ofMinutes(5));
        when(store.acquire(any(), any(), any(), any())).thenThrow(new IllegalStateException("redis down"));
        when(alertParameters.lastAlertedSince(any(), any(), anyCollection(), any())).thenReturn(lastAlert);
        when(results.existsByInpatientIdAndParameterNameAndThresholdLevelAndEvaluatedAtAfter(
                INPATIENT, "SPO2", "NORMAL", lastAlert)).thenReturn(true);

        assertThat(suppression.admit(INPATIENT, VitalParameter.SPO2, VitalLevel.RED)).isTrue();
    }

    @Test
    @DisplayName("Without Redis, a Yellow should also count the Reds of the window")
    void fallbackYellowCountsRed() {
        when(store.isActive(any(), any(), any())).thenThrow(new IllegalStateException("redis down"));

        suppression.admit(INPATIENT, VitalParameter.SPO2, VitalLevel.YELLOW);

        verify(alertParameters).lastAlertedSince(eq(INPATIENT), eq("SPO2"),
                eq(List.of("YELLOW", "RED")), any());
    }

    @Test
    @DisplayName("Resetting and releasing should survive an outage of the store")
    void resetAndReleaseSwallowOutages() {
        org.mockito.Mockito.doThrow(new IllegalStateException("redis down")).when(store).clear(any(), any());
        org.mockito.Mockito.doThrow(new IllegalStateException("redis down")).when(store).release(any(), any(), any());

        suppression.reset(INPATIENT, VitalParameter.SPO2);
        suppression.release(INPATIENT, VitalParameter.SPO2, VitalLevel.RED);
    }
}
