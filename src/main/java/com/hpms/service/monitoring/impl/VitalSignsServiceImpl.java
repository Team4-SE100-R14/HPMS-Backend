package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.request.monitoring.RecordVitalsRequest;
import com.hpms.dto.response.monitoring.AdmittedPatientResponse;
import com.hpms.dto.response.monitoring.AlertEvent;
import com.hpms.dto.response.monitoring.InpatientVitalsContextResponse;
import com.hpms.dto.response.monitoring.InpatientVitalsContextResponse.ParameterLimit;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.monitoring.VitalSignsRecord;
import com.hpms.enums.InpatientStatus;
import com.hpms.enums.VitalCompleteness;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.exception.VitalSignErrorCode;
import com.hpms.mapper.BedMapper;
import com.hpms.mapper.VitalSignsMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.BedReadingRow;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.monitoring.VitalSignsRecordRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.monitoring.VitalSignsRecordedEvent;
import com.hpms.service.monitoring.VitalSignsService;
import com.hpms.service.monitoring.WardScope;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Stores bedside sheets. A sheet is only ever added: the checks that do not need the database run first, then the
 * inpatient record is read {@code FOR SHARE} so a discharge cannot slip in between the status check and the insert.
 * The sheet, its code and its audit entry are one transaction; the rule engine is told about the sheet through an
 * event it handles after the commit, so charting never waits for, or fails because of, the evaluation.
 */
@Service
public class VitalSignsServiceImpl implements VitalSignsService {

    private static final List<ParameterLimit> LIMITS = List.of(
            new ParameterLimit("TEMPERATURE", "°C", MonitoringConstants.TEMPERATURE_MIN, MonitoringConstants.TEMPERATURE_MAX),
            new ParameterLimit("SYSTOLIC_BP", "mmHg", String.valueOf(MonitoringConstants.SYSTOLIC_MIN),
                    String.valueOf(MonitoringConstants.SYSTOLIC_MAX)),
            new ParameterLimit("DIASTOLIC_BP", "mmHg", String.valueOf(MonitoringConstants.DIASTOLIC_MIN),
                    String.valueOf(MonitoringConstants.DIASTOLIC_MAX)),
            new ParameterLimit("PULSE_RATE", "bpm", String.valueOf(MonitoringConstants.PULSE_MIN),
                    String.valueOf(MonitoringConstants.PULSE_MAX)),
            new ParameterLimit("RESPIRATORY_RATE", "breaths/min", String.valueOf(MonitoringConstants.RESPIRATORY_MIN),
                    String.valueOf(MonitoringConstants.RESPIRATORY_MAX)),
            new ParameterLimit("SPO2", "%", String.valueOf(MonitoringConstants.SPO2_MIN),
                    String.valueOf(MonitoringConstants.SPO2_MAX)));

    private final InpatientRecordRepository inpatientRepository;
    private final BedRepository bedRepository;
    private final VitalSignsRecordRepository vitalsRepository;
    private final MedicalStaffRepository staffRepository;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public VitalSignsServiceImpl(InpatientRecordRepository inpatientRepository,
                                 BedRepository bedRepository,
                                 VitalSignsRecordRepository vitalsRepository,
                                 MedicalStaffRepository staffRepository,
                                 CodeGenerator codeGenerator,
                                 AccountAuditRecorder audit,
                                 ApplicationEventPublisher events,
                                 Clock clock) {
        this.inpatientRepository = inpatientRepository;
        this.bedRepository = bedRepository;
        this.vitalsRepository = vitalsRepository;
        this.staffRepository = staffRepository;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdmittedPatientResponse> admittedPatients(Collection<String> departmentCodes) {
        if (departmentCodes == null || departmentCodes.isEmpty()) {
            return List.of();
        }
        List<InpatientRecord> records = inpatientRepository.findByStatusInDepartments(
                InpatientStatus.UNDER_TREATMENT.name(), departmentCodes);
        if (records.isEmpty()) {
            return List.of();
        }
        List<String> inpatientIds = records.stream().map(InpatientRecord::getInpatientId).toList();
        Map<String, List<BedReadingRow>> readingsByInpatient = BedMapper.groupByInpatient(
                bedRepository.findLatestReadings(inpatientIds));
        return records.stream()
                .map(record -> {
                    List<BedReadingRow> rows = readingsByInpatient.getOrDefault(record.getInpatientId(), List.of());
                    Instant latestMeasuredAt = rows.isEmpty() ? null : rows.get(0).measuredAt();
                    return new AdmittedPatientResponse(
                            record.getInpatientId(),
                            record.getHealthRecord().getPatient().getPatientId(),
                            record.getHealthRecord().getPatient().getFullName(),
                            WardScope.codeOf(record),
                            record.getCurrentBed() == null ? null : record.getCurrentBed().getRoomNumber(),
                            record.getCurrentBed() == null ? null : record.getCurrentBed().getBedId(),
                            record.getAdmissionDateTime(),
                            latestMeasuredAt,
                            toParameters(rows));
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public InpatientVitalsContextResponse context(String inpatientId, Collection<String> wards) {
        InpatientRecord record = inpatientRepository.findById(inpatientId)
                .orElseThrow(() -> new AppException(VitalSignErrorCode.INPATIENT_NOT_FOUND));
        requireInWards(record, wards);
        requireUnderTreatment(record);
        Bed bed = record.getCurrentBed();
        VitalSignsResponse latest = vitalsRepository.findValidByInpatient(inpatientId, PageRequest.of(0, 1)).stream()
                .findFirst().map(VitalSignsMapper::toResponse).orElse(null);
        List<AlertEvent.Parameter> latestReadings = latest == null
                ? List.of()
                : toParameters(bedRepository.findLatestReadings(List.of(inpatientId)));
        return new InpatientVitalsContextResponse(
                record.getInpatientId(),
                record.getHealthRecord().getPatient().getPatientId(),
                record.getHealthRecord().getPatient().getFullName(),
                WardScope.codeOf(record),
                bed == null ? null : bed.getRoomNumber(),
                bed == null ? null : bed.getBedId(),
                record.getAdmissionDateTime(),
                LIMITS,
                latest,
                latestReadings);
    }

    private static List<AlertEvent.Parameter> toParameters(List<BedReadingRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        Map<String, BedReadingRow> byParam = rows.stream()
                .collect(Collectors.toMap(BedReadingRow::parameterName, Function.identity(), (first, second) -> first));
        return Arrays.stream(VitalParameter.values())
                .map(parameter -> {
                    BedReadingRow row = byParam.get(parameter.name());
                    if (row == null || row.measuredValue() == null) {
                        return new AlertEvent.Parameter(parameter.name(), null, VitalLevel.MISSING.name());
                    }
                    int scale = parameter == VitalParameter.TEMPERATURE ? 1 : 0;
                    String formatted = row.measuredValue().setScale(scale, RoundingMode.HALF_UP).toPlainString();
                    return new AlertEvent.Parameter(parameter.name(), formatted, row.thresholdLevel());
                })
                .toList();
    }

    @Override
    @Transactional
    public VitalSignsResponse record(RecordVitalsRequest request, String actorUserId, Collection<String> wards) {
        String staffId = staffRepository.findStaffIdByAccountId(actorUserId)
                .orElseThrow(() -> new AppException(SystemErrorCode.FORBIDDEN));
        // Step 1: cheap checks first: at least one value, diastolic below systolic.
        requireAtLeastOneValue(request);
        requireDiastolicBelowSystolic(request);
        // Step 2: the time of measurement cannot be in the future.
        Instant now = clock.instant();
        if (request.measuredAt().isAfter(now)) {
            throw new AppException(VitalSignErrorCode.MEASUREMENT_TIME_IN_FUTURE);
        }

        // Step 3: lock the patient record against a discharge happening at the same time, then check the ward and the
        // status (only a patient under treatment can be charted).
        InpatientRecord record = inpatientRepository.findByIdForShare(request.inpatientId())
                .orElseThrow(() -> new AppException(VitalSignErrorCode.INPATIENT_NOT_FOUND));
        requireInWards(record, wards);
        requireUnderTreatment(record);

        // Step 4: build the sheet. Its code SH-YY-xxxx comes from a counter in this same transaction (no gaps).
        VitalSignsRecord sheet = VitalSignsRecord.builder()
                .vitalsId("vit_" + UUID.randomUUID())
                .vitalsCode(codeGenerator.next(MonitoringConstants.VITALS_CODE_PREFIX))
                .inpatientRecord(record)
                .measurementContext(MonitoringConstants.CONTEXT_INPATIENT)
                .recordedDateTime(request.measuredAt())
                .pulseRate(request.pulseRate())
                .temperature(request.temperature())
                .systolicBp(request.systolicBp())
                .diastolicBp(request.diastolicBp())
                .respiratoryRate(request.respiratoryRate())
                .spo2(request.spo2())
                .consciousnessLevel(request.consciousnessLevel())
                .supplementalOxygen(Boolean.TRUE.equals(request.supplementalOxygen()))
                .recordedBy(staffRepository.getReferenceById(staffId))
                .createdAt(now)
                .build();
        // Step 5: a sheet with all six values is COMPLETE; otherwise it is INCOMPLETE_VITAL_SIGNS (never "normal").
        boolean complete = VitalSignsMapper.missingParameters(sheet).isEmpty();
        sheet.setCompletenessStatus((complete ? VitalCompleteness.COMPLETE
                : VitalCompleteness.INCOMPLETE_VITAL_SIGNS).name());
        vitalsRepository.save(sheet);

        // Step 6: audit who charted which sheet; the measured values are not written to the audit log.
        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_VITAL_SIGNS, sheet.getVitalsId(),
                AuditJson.object()
                        .put("vitalsCode", sheet.getVitalsCode())
                        .put("inpatientId", record.getInpatientId())
                        .put("completeness", sheet.getCompletenessStatus())
                        .build());
        // Step 7: tell the rule engine. It reacts only after this transaction commits, so a rolled-back sheet is
        // never evaluated.
        events.publishEvent(new VitalSignsRecordedEvent(sheet.getVitalsId(), record.getInpatientId()));
        return VitalSignsMapper.toResponse(sheet);
    }

    private static void requireUnderTreatment(InpatientRecord record) {
        if (!InpatientStatus.UNDER_TREATMENT.is(record.getStatus())) {
            throw new AppException(VitalSignErrorCode.INPATIENT_NOT_UNDER_TREATMENT);
        }
    }

    private static void requireAtLeastOneValue(RecordVitalsRequest request) {
        if (request.pulseRate() == null && request.temperature() == null && request.systolicBp() == null
                && request.diastolicBp() == null && request.respiratoryRate() == null && request.spo2() == null) {
            throw new AppException(VitalSignErrorCode.NO_VITAL_VALUE);
        }
    }

    /** Both pressures present: the diastolic one must be the lower (REQ-REC-01 exception 1). */
    private static void requireDiastolicBelowSystolic(RecordVitalsRequest request) {
        if (request.systolicBp() != null && request.diastolicBp() != null
                && request.diastolicBp() >= request.systolicBp()) {
            throw new AppException(VitalSignErrorCode.BLOOD_PRESSURE_INVALID);
        }
    }


    @Override
    @Transactional(readOnly = true)
    public Page<VitalSignsResponse> history(String inpatientId, boolean includeVoided, Pageable pageable,
                                            Collection<String> wards) {
        InpatientRecord record = inpatientRepository.findById(inpatientId)
                .orElseThrow(() -> new AppException(VitalSignErrorCode.INPATIENT_NOT_FOUND));
        requireInWards(record, wards);
        return vitalsRepository.findHistory(inpatientId, includeVoided, pageable).map(VitalSignsMapper::toResponse);
    }

    /** A patient of another ward is reported as not found, so nothing is revealed about it. */
    private static void requireInWards(InpatientRecord record, Collection<String> wards) {
        if (!WardScope.isVisible(record, wards)) {
            throw new AppException(VitalSignErrorCode.INPATIENT_NOT_FOUND);
        }
    }
}
