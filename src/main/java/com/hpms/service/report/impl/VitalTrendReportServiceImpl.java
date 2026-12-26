package com.hpms.service.report.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.report.VitalTrendReportResponse;
import com.hpms.dto.response.report.VitalTrendReportResponse.Bucket;
import com.hpms.dto.response.report.VitalTrendReportResponse.Point;
import com.hpms.dto.response.report.VitalTrendReportResponse.ReferenceRange;
import com.hpms.dto.response.report.VitalTrendReportResponse.Series;
import com.hpms.entity.monitoring.VitalThresholdConfig;
import com.hpms.enums.VitalParameter;
import com.hpms.enums.VitalResolution;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.monitoring.VitalThresholdConfigRepository;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.report.VitalTrendRepository;
import com.hpms.repository.report.VitalTrendRepository.SheetRow;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.report.VitalTrendReportService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Service
public class VitalTrendReportServiceImpl implements VitalTrendReportService {

    private final VitalTrendRepository repository;
    private final VitalThresholdConfigRepository thresholdRepository;
    private final HealthRecordRepository healthRecordRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final InpatientRecordRepository inpatientRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate readOnly;

    public VitalTrendReportServiceImpl(VitalTrendRepository repository,
                                       VitalThresholdConfigRepository thresholdRepository,
                                       HealthRecordRepository healthRecordRepository,
                                       ClinicalEncounterRepository encounterRepository,
                                       InpatientRecordRepository inpatientRepository,
                                       EncounterAccessPolicy accessPolicy, AccountAuditRecorder audit, Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.thresholdRepository = thresholdRepository;
        this.healthRecordRepository = healthRecordRepository;
        this.encounterRepository = encounterRepository;
        this.inpatientRepository = inpatientRepository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.clock = clock;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.readOnly.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public VitalTrendReportResponse generate(String patientId, List<VitalParameter> parameters,
                                             VitalResolution resolution, String actorUserId) {
        if (patientId == null || !patientId.matches(ReportConstants.PATIENT_CODE_REGEX)) {
            throw new AppException(ReportErrorCode.INVALID_PATIENT_CODE);
        }
        String staffId = accessPolicy.staffIdOf(actorUserId)
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
        List<VitalParameter> chosen = parameters == null || parameters.isEmpty()
                ? List.of(VitalParameter.values()) : parameters.stream().distinct().toList();
        try {
            Data data = readOnly.execute(status -> read(patientId, staffId));
            VitalTrendReportResponse report = new VitalTrendReportResponse(patientId, resolution, clock.instant(),
                    chosen.stream().map(p -> series(p, data, resolution)).toList());
            // what was read is counted, never written out
            audit.record(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HEALTH_RECORD, patientId,
                    AuditJson.object().put("report", ReportConstants.ENTITY_VITAL_TREND_REPORT)
                            .put("sheetCount", String.valueOf(data.sheets().size())).build());
            return report;
        } catch (AppException refusal) {
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HEALTH_RECORD,
                    patientId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                            ? patientId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : patientId,
                    AuditJson.object().put("reason", refusal.getCode()).build());
            throw refusal;
        }
    }

    private Data read(String patientId, String staffId) {
        if (healthRecordRepository.findByPatient_PatientId(patientId).isEmpty()) {
            throw new AppException(ReportErrorCode.HEALTH_RECORD_NOT_FOUND);
        }
        // a doctor who ever examined the patient, or was attending doctor of a stay, may follow the long-term trend
        if (!encounterRepository.existsByPatient_PatientIdAndDoctor_StaffId(patientId, staffId)
                && !inpatientRepository.existsByHealthRecord_Patient_PatientIdAndAttendingDoctor_StaffId(
                        patientId, staffId)) {
            throw new AppException(ReportErrorCode.PATIENT_ACCESS_DENIED);
        }
        List<SheetRow> sheets = repository.sheetsOf(patientId);
        if (sheets.isEmpty()) {
            throw new AppException(ReportErrorCode.NO_VITAL_DATA);
        }
        Map<String, VitalThresholdConfig> thresholds = new LinkedHashMap<>();
        thresholdRepository.findAll().forEach(t -> thresholds.put(t.getParameterName(), t));
        return new Data(sheets, thresholds);
    }

    private static Series series(VitalParameter parameter, Data data, VitalResolution resolution) {
        Function<SheetRow, Number> value = switch (parameter) {
            case SYSTOLIC_BP -> SheetRow::getSystolicBp;
            case DIASTOLIC_BP -> SheetRow::getDiastolicBp;
            case PULSE_RATE -> SheetRow::getPulseRate;
            case SPO2 -> SheetRow::getSpo2;
            case TEMPERATURE -> SheetRow::getTemperature;
            case RESPIRATORY_RATE -> SheetRow::getRespiratoryRate;
        };
        // a sheet that left this sign out is not a measurement of it, so it is not in the series
        List<Point> all = new ArrayList<>();
        Map<String, double[]> stats = new LinkedHashMap<>(); // count, sum, min, max, alerted
        for (SheetRow sheet : data.sheets()) {
            Number measured = value.apply(sheet);
            if (measured == null || sheet.getRecordedAt() == null) {
                continue;
            }
            double v = measured.doubleValue();
            boolean alerted = isParameterAlerted(sheet, parameter);
            all.add(new Point(sheet.getRecordedAt(), v, alerted));
            double[] s = stats.computeIfAbsent(
                    resolution.labelOf(sheet.getRecordedAt().atZone(AccountConstants.HOSPITAL_ZONE)),
                    k -> new double[] {0, 0, Double.MAX_VALUE, -Double.MAX_VALUE, 0});
            s[0]++;
            s[1] += v;
            s[2] = Math.min(s[2], v);
            s[3] = Math.max(s[3], v);
            s[4] += alerted ? 1 : 0;
        }
        List<Bucket> buckets = stats.entrySet().stream().map(e -> new Bucket(e.getKey(), (long) e.getValue()[0],
                Math.round(e.getValue()[1] / e.getValue()[0] * 100.0) / 100.0, e.getValue()[2], e.getValue()[3],
                (long) e.getValue()[4])).toList();
        boolean truncated = all.size() > ReportConstants.MAX_SERIES_POINTS;
        List<Point> points = truncated ? all.subList(all.size() - ReportConstants.MAX_SERIES_POINTS, all.size()) : all;
        boolean trend = all.size() >= 2;
        return new Series(parameter, range(data.thresholds().get(parameter.name())), trend,
                trend ? null : ReportConstants.MSG_MIN_READINGS, truncated, points, buckets);
    }

    private static boolean isParameterAlerted(SheetRow sheet, VitalParameter parameter) {
        String alertedParams = sheet.getAlertedParameters();
        if (alertedParams != null) {
            if (alertedParams.isBlank()) {
                return false;
            }
            for (String token : alertedParams.split(",")) {
                if (parameter.name().equals(token.strip())) {
                    return true;
                }
            }
            return false;
        }
        return Boolean.TRUE.equals(sheet.getAlerted());
    }

    private static ReferenceRange range(VitalThresholdConfig config) {
        return config == null ? null : new ReferenceRange(number(config.getRedLowMax()),
                number(config.getYellowLowMax()), number(config.getYellowHighMin()), number(config.getRedHighMin()));
    }

    private static Double number(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    private record Data(List<SheetRow> sheets, Map<String, VitalThresholdConfig> thresholds) {
    }
}
