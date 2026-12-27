package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.request.monitoring.UpdateMonitoringThresholdsRequest;
import com.hpms.dto.request.monitoring.UpdateMonitoringThresholdsRequest.ParameterThresholdInput;
import com.hpms.dto.response.monitoring.MonitoringThresholdConfigResponse;
import com.hpms.dto.response.monitoring.MonitoringThresholdConfigResponse.ParameterThreshold;
import com.hpms.entity.monitoring.MonitoringSetting;
import com.hpms.entity.monitoring.VitalThresholdConfig;
import com.hpms.enums.VitalParameter;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.monitoring.MonitoringSettingRepository;
import com.hpms.repository.monitoring.VitalThresholdConfigRepository;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.monitoring.MonitoringThresholdAdminService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MonitoringThresholdAdminServiceImpl implements MonitoringThresholdAdminService {

    private static final Logger log = LoggerFactory.getLogger(MonitoringThresholdAdminServiceImpl.class);
    private static final String AUDIT_TARGET_ID = "SPTT_THRESHOLDS";

    private record ParameterSpec(String labelVi, String unit, BigDecimal min, BigDecimal max,
                                 boolean supportsUpperBound, int maxDecimalPlaces) {
    }

    private static final Map<VitalParameter, ParameterSpec> SPECS = Map.of(
            VitalParameter.TEMPERATURE, new ParameterSpec("Nhiệt độ", "°C",
                    new BigDecimal(MonitoringConstants.TEMPERATURE_MIN),
                    new BigDecimal(MonitoringConstants.TEMPERATURE_MAX), true, 1),
            VitalParameter.SYSTOLIC_BP, new ParameterSpec("Huyết áp tâm thu", "mmHg",
                    BigDecimal.valueOf(MonitoringConstants.SYSTOLIC_MIN),
                    BigDecimal.valueOf(MonitoringConstants.SYSTOLIC_MAX), true, 0),
            VitalParameter.DIASTOLIC_BP, new ParameterSpec("Huyết áp tâm trương", "mmHg",
                    BigDecimal.valueOf(MonitoringConstants.DIASTOLIC_MIN),
                    BigDecimal.valueOf(MonitoringConstants.DIASTOLIC_MAX), true, 0),
            VitalParameter.PULSE_RATE, new ParameterSpec("Mạch", "lần/phút",
                    BigDecimal.valueOf(MonitoringConstants.PULSE_MIN),
                    BigDecimal.valueOf(MonitoringConstants.PULSE_MAX), true, 0),
            VitalParameter.RESPIRATORY_RATE, new ParameterSpec("Nhịp thở", "lần/phút",
                    BigDecimal.valueOf(MonitoringConstants.RESPIRATORY_MIN),
                    BigDecimal.valueOf(MonitoringConstants.RESPIRATORY_MAX), true, 0),
            VitalParameter.SPO2, new ParameterSpec("SpO2", "%",
                    BigDecimal.valueOf(MonitoringConstants.SPO2_MIN),
                    BigDecimal.valueOf(MonitoringConstants.SPO2_MAX), false, 0)
    );

    private static final List<VitalParameter> DISPLAY_ORDER = List.of(
            VitalParameter.TEMPERATURE,
            VitalParameter.SYSTOLIC_BP,
            VitalParameter.DIASTOLIC_BP,
            VitalParameter.PULSE_RATE,
            VitalParameter.RESPIRATORY_RATE,
            VitalParameter.SPO2
    );

    private final VitalThresholdConfigRepository thresholdRepository;
    private final MonitoringSettingRepository settingRepository;
    private final MonitoringConfigProvider configProvider;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public MonitoringThresholdAdminServiceImpl(VitalThresholdConfigRepository thresholdRepository,
                                               MonitoringSettingRepository settingRepository,
                                               MonitoringConfigProvider configProvider,
                                               AccountAuditRecorder audit,
                                               Clock clock,
                                               PlatformTransactionManager transactionManager) {
        this.thresholdRepository = thresholdRepository;
        this.settingRepository = settingRepository;
        this.configProvider = configProvider;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional(readOnly = true)
    public MonitoringThresholdConfigResponse getConfig() {
        return readCurrentConfig();
    }

    @Override
    public MonitoringThresholdConfigResponse updateConfig(UpdateMonitoringThresholdsRequest request,
                                                          String actorUserId) {
        Map<VitalParameter, ParameterThresholdInput> validatedInputs = validateInputs(request);

        MonitoringThresholdConfigResponse updated = transaction.execute(status -> {
            Map<String, VitalThresholdConfig> existingByName = thresholdRepository.findAll().stream()
                    .collect(Collectors.toMap(VitalThresholdConfig::getParameterName, Function.identity()));
            Instant now = clock.instant();
            List<String> changedParameters = new ArrayList<>();

            for (Map.Entry<VitalParameter, ParameterThresholdInput> entry : validatedInputs.entrySet()) {
                VitalParameter param = entry.getKey();
                ParameterThresholdInput input = entry.getValue();
                VitalThresholdConfig entity = existingByName.get(param.name());
                if (entity == null) {
                    entity = new VitalThresholdConfig(param.name(), null, null, null, null, now);
                }
                boolean paramChanged = !sameNumber(entity.getRedLowMax(), input.redLowMax())
                        || !sameNumber(entity.getYellowLowMax(), input.yellowLowMax())
                        || !sameNumber(entity.getYellowHighMin(), input.yellowHighMin())
                        || !sameNumber(entity.getRedHighMin(), input.redHighMin());
                if (paramChanged) {
                    entity.setRedLowMax(input.redLowMax());
                    entity.setYellowLowMax(input.yellowLowMax());
                    entity.setYellowHighMin(input.yellowHighMin());
                    entity.setRedHighMin(input.redHighMin());
                    entity.setUpdatedAt(now);
                    thresholdRepository.save(entity);
                    changedParameters.add(param.name());
                }
            }

            AuditJson auditDiff = AuditJson.object();
            boolean anyChange = !changedParameters.isEmpty();
            if (!changedParameters.isEmpty()) {
                auditDiff.put("changedParameters", String.join(",", changedParameters));
            }
            if (updateSetting(MonitoringConstants.SETTING_YELLOW_PARAMETER_COUNT,
                    request.yellowParameterCount(), auditDiff)) {
                anyChange = true;
            }
            if (updateSetting(MonitoringConstants.SETTING_SUPPRESSION_MINUTES,
                    request.alertSuppressionMinutes(), auditDiff)) {
                anyChange = true;
            }

            if (anyChange) {
                audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_MONITORING_CONFIG,
                        AUDIT_TARGET_ID, auditDiff.build());
                log.info("SPTT monitoring thresholds updated by user ID: {} (changedParameters={})",
                        actorUserId, changedParameters);
            }
            return readCurrentConfig();
        });

        // Refresh runtime snapshot after the write transaction commits so live SPTT evaluation uses new values at once.
        configProvider.refresh();
        return updated;
    }

    private MonitoringThresholdConfigResponse readCurrentConfig() {
        Map<String, VitalThresholdConfig> rows = thresholdRepository.findAll().stream()
                .collect(Collectors.toMap(VitalThresholdConfig::getParameterName, Function.identity()));
        List<ParameterThreshold> parameters = new ArrayList<>(DISPLAY_ORDER.size());
        for (VitalParameter param : DISPLAY_ORDER) {
            VitalThresholdConfig row = rows.get(param.name());
            if (row == null) {
                throw new IllegalStateException("No threshold configured for " + param);
            }
            ParameterSpec spec = SPECS.get(param);
            parameters.add(new ParameterThreshold(
                    param.name(), spec.unit(), spec.min(), spec.max(), spec.supportsUpperBound(),
                    row.getRedLowMax(), row.getYellowLowMax(), row.getYellowHighMin(), row.getRedHighMin(),
                    row.getUpdatedAt()));
        }
        int yellowCount = readSetting(MonitoringConstants.SETTING_YELLOW_PARAMETER_COUNT);
        int suppressionMinutes = readSetting(MonitoringConstants.SETTING_SUPPRESSION_MINUTES);
        return new MonitoringThresholdConfigResponse(parameters, yellowCount, suppressionMinutes);
    }

    private boolean updateSetting(String key, int nextValue, AuditJson auditDiff) {
        MonitoringSetting setting = settingRepository.findById(key)
                .orElseGet(() -> new MonitoringSetting(key, nextValue));
        int previous = setting.getSettingValue();
        if (settingRepository.existsById(key) && previous == nextValue) {
            return false;
        }
        setting.setSettingValue(nextValue);
        settingRepository.save(setting);
        auditDiff.change(key, String.valueOf(previous), String.valueOf(nextValue));
        return true;
    }

    private int readSetting(String key) {
        return settingRepository.findById(key)
                .orElseThrow(() -> new IllegalStateException("No monitoring setting " + key))
                .getSettingValue();
    }

    private Map<VitalParameter, ParameterThresholdInput> validateInputs(UpdateMonitoringThresholdsRequest request) {
        if (request.yellowParameterCount() == null
                || request.yellowParameterCount() < 1
                || request.yellowParameterCount() > 6) {
            throw invalid("Số chỉ số mức Vàng kích hoạt cảnh báo phải từ 1 đến 6.");
        }
        if (request.alertSuppressionMinutes() == null
                || request.alertSuppressionMinutes() < 1
                || request.alertSuppressionMinutes() > 1440) {
            throw invalid("Thời gian nén cảnh báo lặp phải từ 1 đến 1440 phút.");
        }
        if (request.parameters() == null || request.parameters().isEmpty()) {
            throw invalid("Danh sách ngưỡng sinh hiệu không được để trống.");
        }

        Map<VitalParameter, ParameterThresholdInput> byParam = new EnumMap<>(VitalParameter.class);
        for (ParameterThresholdInput input : request.parameters()) {
            VitalParameter param = parseParameter(input.parameterName());
            if (byParam.containsKey(param)) {
                throw invalid("Thông số " + SPECS.get(param).labelVi() + " bị trùng lặp trong yêu cầu.");
            }
            validateParameterBounds(param, input);
            byParam.put(param, input);
        }
        return byParam;
    }

    private static VitalParameter parseParameter(String name) {
        if (name == null || name.isBlank()) {
            throw invalid("Tên thông số sinh hiệu không được để trống.");
        }
        try {
            return VitalParameter.valueOf(name.strip());
        } catch (IllegalArgumentException e) {
            throw invalid("Thông số sinh hiệu không hợp lệ: " + name);
        }
    }

    private static void validateParameterBounds(VitalParameter param, ParameterThresholdInput input) {
        ParameterSpec spec = SPECS.get(param);
        BigDecimal redLow = input.redLowMax();
        BigDecimal yellowLow = input.yellowLowMax();
        BigDecimal yellowHigh = input.yellowHighMin();
        BigDecimal redHigh = input.redHighMin();

        if (redLow == null || yellowLow == null) {
            throw invalid(spec.labelVi() + ": cần nhập đầy đủ ngưỡng Đỏ thấp và Vàng thấp.");
        }
        if (spec.supportsUpperBound()) {
            if (yellowHigh == null || redHigh == null) {
                throw invalid(spec.labelVi() + ": cần nhập đầy đủ ngưỡng Vàng cao và Đỏ cao.");
            }
        } else if (yellowHigh != null || redHigh != null) {
            throw invalid(spec.labelVi() + ": không áp dụng ngưỡng cảnh báo trên.");
        }

        checkBound(spec, "Đỏ thấp", redLow);
        checkBound(spec, "Vàng thấp", yellowLow);
        if (yellowHigh != null) {
            checkBound(spec, "Vàng cao", yellowHigh);
        }
        if (redHigh != null) {
            checkBound(spec, "Đỏ cao", redHigh);
        }

        if (redLow.compareTo(yellowLow) >= 0) {
            throw invalid(spec.labelVi() + ": ngưỡng Đỏ thấp phải nhỏ hơn ngưỡng Vàng thấp.");
        }
        if (yellowHigh != null && yellowLow.compareTo(yellowHigh) >= 0) {
            throw invalid(spec.labelVi() + ": ngưỡng Vàng thấp phải nhỏ hơn ngưỡng Vàng cao.");
        }
        if (yellowHigh != null && redHigh != null && yellowHigh.compareTo(redHigh) >= 0) {
            throw invalid(spec.labelVi() + ": ngưỡng Vàng cao phải nhỏ hơn ngưỡng Đỏ cao.");
        }
    }

    private static void checkBound(ParameterSpec spec, String boundLabel, BigDecimal value) {
        if (value.compareTo(spec.min()) < 0 || value.compareTo(spec.max()) > 0) {
            throw invalid(spec.labelVi() + " (" + boundLabel + ") phải nằm trong miền sinh lý "
                    + spec.min().toPlainString() + " – " + spec.max().toPlainString() + " " + spec.unit() + ".");
        }
        int scale = Math.max(0, value.stripTrailingZeros().scale());
        if (scale > spec.maxDecimalPlaces()) {
            String message = spec.maxDecimalPlaces() == 0
                    ? spec.labelVi() + " (" + boundLabel + ") phải là số nguyên."
                    : spec.labelVi() + " (" + boundLabel + ") chỉ hỗ trợ tối đa "
                            + spec.maxDecimalPlaces() + " chữ số thập phân.";
            throw invalid(message);
        }
    }

    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.compareTo(b) == 0;
    }

    private static AppException invalid(String message) {
        return new AppException(SystemErrorCode.INVALID_PARAMETER, message);
    }
}
