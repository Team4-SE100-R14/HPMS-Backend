package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.request.monitoring.UpdateMonitoringThresholdsRequest;
import com.hpms.dto.request.monitoring.UpdateMonitoringThresholdsRequest.ParameterThresholdInput;
import com.hpms.dto.response.monitoring.MonitoringThresholdConfigResponse;
import com.hpms.entity.monitoring.MonitoringSetting;
import com.hpms.entity.monitoring.VitalThresholdConfig;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.exception.AppException;
import com.hpms.repository.monitoring.MonitoringSettingRepository;
import com.hpms.repository.monitoring.VitalThresholdConfigRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MonitoringThresholdAdminServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-27T14:30:00Z");
    private static final String ADMIN_USER_ID = "usr_admin_01";

    @Mock private VitalThresholdConfigRepository thresholdRepository;
    @Mock private MonitoringSettingRepository settingRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private Map<String, VitalThresholdConfig> thresholdStore;
    private Map<String, MonitoringSetting> settingStore;
    private CachedMonitoringConfigProvider configProvider;
    private MonitoringThresholdAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        thresholdStore = new LinkedHashMap<>();
        putThreshold("TEMPERATURE", "35.0", "36.0", "38.1", "39.1");
        putThreshold("SYSTOLIC_BP", "90", "100", "141", "220");
        putThreshold("DIASTOLIC_BP", "49", "59", "90", "120");
        putThreshold("PULSE_RATE", "40", "50", "101", "131");
        putThreshold("RESPIRATORY_RATE", "8", "11", "21", "25");
        putThreshold("SPO2", "91", "93", null, null);

        settingStore = new LinkedHashMap<>();
        settingStore.put(MonitoringConstants.SETTING_YELLOW_PARAMETER_COUNT,
                new MonitoringSetting(MonitoringConstants.SETTING_YELLOW_PARAMETER_COUNT, 2));
        settingStore.put(MonitoringConstants.SETTING_SUPPRESSION_MINUTES,
                new MonitoringSetting(MonitoringConstants.SETTING_SUPPRESSION_MINUTES, 15));

        when(thresholdRepository.findAll()).thenAnswer(call -> List.copyOf(thresholdStore.values()));
        when(thresholdRepository.save(any(VitalThresholdConfig.class))).thenAnswer(call -> {
            VitalThresholdConfig saved = call.getArgument(0);
            thresholdStore.put(saved.getParameterName(), saved);
            return saved;
        });
        when(settingRepository.findById(anyString())).thenAnswer(call ->
                Optional.ofNullable(settingStore.get(call.getArgument(0, String.class))));
        when(settingRepository.existsById(anyString())).thenAnswer(call ->
                settingStore.containsKey(call.getArgument(0, String.class)));
        when(settingRepository.save(any(MonitoringSetting.class))).thenAnswer(call -> {
            MonitoringSetting saved = call.getArgument(0);
            settingStore.put(saved.getSettingKey(), saved);
            return saved;
        });
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        configProvider = new CachedMonitoringConfigProvider(thresholdRepository, settingRepository, clock);
        service = new MonitoringThresholdAdminServiceImpl(thresholdRepository, settingRepository,
                configProvider, audit, clock, transactionManager);
    }

    private void putThreshold(String name, String redLow, String yellowLow, String yellowHigh, String redHigh) {
        thresholdStore.put(name, new VitalThresholdConfig(
                name, bd(redLow), bd(yellowLow), bd(yellowHigh), bd(redHigh), NOW.minusSeconds(3600)));
    }

    private static BigDecimal bd(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    @Test
    @DisplayName("getConfig returns all 6 SPTT parameters in display order along with policy settings")
    void readsAllThresholdsAndSettings() {
        MonitoringThresholdConfigResponse config = service.getConfig();

        assertThat(config.parameters()).hasSize(6);
        assertThat(config.parameters().get(0).parameterName()).isEqualTo("TEMPERATURE");
        assertThat(config.parameters().get(5).parameterName()).isEqualTo("SPO2");
        assertThat(config.parameters().get(5).supportsUpperBound()).isFalse();
        assertThat(config.yellowParameterCount()).isEqualTo(2);
        assertThat(config.alertSuppressionMinutes()).isEqualTo(15);
    }

    @Test
    @DisplayName("Updating thresholds persists changes, writes audit log, and immediately refreshes CachedMonitoringConfigProvider")
    void updatesPersistAuditAndRefreshLiveEvaluation() {
        // Warm cache with original thresholds: SpO2 92 is YELLOW (redLowMax=91, yellowLowMax=93)
        assertThat(configProvider.band(VitalParameter.SPO2).classify(bd("92"))).isEqualTo(VitalLevel.YELLOW);
        assertThat(configProvider.suppressionWindow()).isEqualTo(Duration.ofMinutes(15));

        UpdateMonitoringThresholdsRequest request = new UpdateMonitoringThresholdsRequest(
                List.of(
                        new ParameterThresholdInput("SPO2", bd("92"), bd("94"), null, null),
                        new ParameterThresholdInput("TEMPERATURE", bd("34.5"), bd("35.8"), bd("38.0"), bd("39.5"))
                ),
                3,
                20
        );

        MonitoringThresholdConfigResponse response = service.updateConfig(request, ADMIN_USER_ID);

        assertThat(response.yellowParameterCount()).isEqualTo(3);
        assertThat(response.alertSuppressionMinutes()).isEqualTo(20);
        // Live cached snapshot must reflect the update immediately without waiting 60s
        assertThat(configProvider.band(VitalParameter.SPO2).classify(bd("92"))).isEqualTo(VitalLevel.RED);
        assertThat(configProvider.yellowParameterCount()).isEqualTo(3);
        assertThat(configProvider.suppressionWindow()).isEqualTo(Duration.ofMinutes(20));

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(ADMIN_USER_ID), eq(AuditConstants.ACTION_UPDATE),
                eq(AuditConstants.ENTITY_MONITORING_CONFIG), eq("SPTT_THRESHOLDS"), diff.capture());
        assertThat(diff.getValue())
                .contains("SPO2")
                .contains("TEMPERATURE")
                .contains("YELLOW_PARAMETER_COUNT")
                .contains("ALERT_SUPPRESSION_MINUTES");
    }

    @Test
    @DisplayName("Rejects invalid threshold ordering, out-of-range physiological values, and upper bounds on SpO2")
    void rejectsInvalidThresholds() {
        // Red low >= Yellow low
        assertInvalid(new UpdateMonitoringThresholdsRequest(
                List.of(new ParameterThresholdInput("PULSE_RATE", bd("60"), bd("50"), bd("101"), bd("131"))),
                2, 15));
        // Yellow low >= Yellow high
        assertInvalid(new UpdateMonitoringThresholdsRequest(
                List.of(new ParameterThresholdInput("SYSTOLIC_BP", bd("90"), bd("150"), bd("141"), bd("220"))),
                2, 15));
        // Yellow high >= Red high
        assertInvalid(new UpdateMonitoringThresholdsRequest(
                List.of(new ParameterThresholdInput("TEMPERATURE", bd("35.0"), bd("36.0"), bd("39.5"), bd("39.1"))),
                2, 15));
        // Out of physiological bounds (SpO2 min 50)
        assertInvalid(new UpdateMonitoringThresholdsRequest(
                List.of(new ParameterThresholdInput("SPO2", bd("45"), bd("93"), null, null)),
                2, 15));
        // Upper bound set on SpO2
        assertInvalid(new UpdateMonitoringThresholdsRequest(
                List.of(new ParameterThresholdInput("SPO2", bd("91"), bd("93"), bd("99"), bd("100"))),
                2, 15));
        // Non-positive suppression window
        assertInvalid(new UpdateMonitoringThresholdsRequest(
                List.of(new ParameterThresholdInput("SPO2", bd("91"), bd("93"), null, null)),
                2, 0));

        verify(thresholdRepository, never()).save(any());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    private void assertInvalid(UpdateMonitoringThresholdsRequest request) {
        assertThatThrownBy(() -> service.updateConfig(request, ADMIN_USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("SYS_006"));
    }
}
