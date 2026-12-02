package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.entity.auth.Department;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.monitoring.MedicalAlert;
import com.hpms.entity.monitoring.MedicalAlertParameter;
import com.hpms.entity.monitoring.VitalParameterResult;
import com.hpms.entity.monitoring.VitalSignsRecord;
import com.hpms.enums.InpatientStatus;
import com.hpms.enums.VitalAssessment;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.mapper.VitalSignsMapper;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.repository.monitoring.VitalParameterResultRepository;
import com.hpms.repository.monitoring.VitalSignsRecordRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.monitoring.AlertNotification;
import com.hpms.service.monitoring.AlertSuppression;
import com.hpms.service.monitoring.BedLocation;
import com.hpms.service.monitoring.EvaluationOutcome;
import com.hpms.service.monitoring.EvaluationOutcome.Disposition;
import com.hpms.service.monitoring.MonitoringConfigProvider;
import com.hpms.service.monitoring.VitalSignsEvaluator;
import com.hpms.service.monitoring.rule.Assessment;
import com.hpms.service.monitoring.rule.ParameterReading;
import com.hpms.service.monitoring.rule.RuleEngine;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The rule engine of one sheet. Every parameter is classified and its level stored, whatever happens next. Then, for a
 * sheet that is the newest of its patient, the rules decide; the parameters of a verdict that are not held back by
 * the cooldown go into one alert, the held-back ones are only reported as silent telemetry.
 *
 * <p>The cooldown is taken parameter by parameter before the alert is stored and given back if the transaction does
 * not commit, so a failed save never leaves a parameter silenced without an alert.
 */
@Service
public class VitalSignsEvaluatorImpl implements VitalSignsEvaluator {

    private static final Logger log = LoggerFactory.getLogger(VitalSignsEvaluatorImpl.class);

    private final VitalSignsRecordRepository vitalsRepository;
    private final InpatientRecordRepository inpatientRepository;
    private final VitalParameterResultRepository resultRepository;
    private final MedicalAlertRepository alertRepository;
    private final MedicalAlertParameterRepository alertParameterRepository;
    private final MonitoringConfigProvider config;
    private final RuleEngine ruleEngine;
    private final AlertSuppression suppression;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public VitalSignsEvaluatorImpl(VitalSignsRecordRepository vitalsRepository,
                                   InpatientRecordRepository inpatientRepository,
                                   VitalParameterResultRepository resultRepository,
                                   MedicalAlertRepository alertRepository,
                                   MedicalAlertParameterRepository alertParameterRepository,
                                   MonitoringConfigProvider config,
                                   RuleEngine ruleEngine,
                                   AlertSuppression suppression,
                                   CodeGenerator codeGenerator,
                                   AccountAuditRecorder audit,
                                   Clock clock) {
        this.vitalsRepository = vitalsRepository;
        this.inpatientRepository = inpatientRepository;
        this.resultRepository = resultRepository;
        this.alertRepository = alertRepository;
        this.alertParameterRepository = alertParameterRepository;
        this.config = config;
        this.ruleEngine = ruleEngine;
        this.suppression = suppression;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public EvaluationOutcome evaluate(String vitalsId) {
        // Step 1a: lock the sheet row, the same row a void locks. A void that commits first is seen below (voidedAt);
        // a void that comes later waits for this transaction and then finds the alert stored here, so it can mark it.
        VitalSignsRecord sheet = vitalsRepository.findByIdForUpdate(vitalsId).orElse(null);
        // Step 1b: skip a sheet that is gone, is not an inpatient sheet, was voided, or was already evaluated.
        if (sheet == null || sheet.getInpatientRecord() == null || sheet.getVoidedAt() != null
                || resultRepository.existsByVitalsRecordVitalsId(vitalsId)) {
            return EvaluationOutcome.skipped(vitalsId, null);
        }
        String inpatientId = sheet.getInpatientRecord().getInpatientId();
        // Step 1c: lock the patient, so two sheets of one patient are evaluated one after the other. Without it an
        // older RED sheet could take the cooldown just after a newer NORMAL sheet cleared it. (Lock order is always
        // sheet, then patient; a void takes only the sheet.)
        InpatientRecord inpatient = inpatientRepository.findByIdForUpdate(inpatientId).orElse(null);
        if (inpatient == null) {
            return EvaluationOutcome.skipped(vitalsId, inpatientId);
        }
        Department ward = wardOf(inpatient);
        Bed bed = inpatient.getCurrentBed();
        BedLocation location = new BedLocation(ward.getDepartmentCode(), bed == null ? null : bed.getRoomNumber(),
                bed == null ? null : bed.getBedId());

        // Step 2: classify each of the six parameters as NORMAL, YELLOW, RED or MISSING and store the levels.
        List<ParameterReading> readings = classify(sheet);
        storeResults(sheet, inpatientId, readings);

        // Step 3: a patient who is no longer under treatment gets no alert (the levels above are still kept).
        if (!InpatientStatus.UNDER_TREATMENT.is(inpatient.getStatus())) {
            return EvaluationOutcome.skipped(vitalsId, inpatientId);
        }
        // Step 4: a sheet measured before one already charted is a back-fill. Its levels are kept, but it raises no
        // alert and leaves the cooldown alone, because an old reading says nothing about the patient now.
        if (vitalsRepository.existsValidMeasuredAfter(inpatientId, vitalsId, sheet.getRecordedDateTime())) {
            // an older reading entered late says nothing about how the patient is now
            log.info("Sheet {} was measured before a sheet already charted: levels stored, no alert", vitalsId);
            return outcome(sheet, Disposition.BACKFILLED, null, null, List.of(), location, readings);
        }

        // Step 5: a parameter that is normal again ends its cooldown, so the next breach alerts at once.
        // A parameter that was not measured (MISSING) does not.
        readings.stream().filter(reading -> reading.level() == VitalLevel.NORMAL)
                .forEach(reading -> suppression.reset(inpatientId, reading.parameter()));

        // Step 6: apply the rules R1/R2/R3 to the six levels (no score is computed).
        Assessment assessment = ruleEngine.assess(readings);
        if (assessment.verdict() != VitalAssessment.RED_ALERT && assessment.verdict() != VitalAssessment.YELLOW_ALERT) {
            return outcome(sheet, Disposition.EVALUATED, assessment.verdict(), null, List.of(), location, readings);
        }

        // Step 7: a red verdict alerts as RED, a yellow verdict as YELLOW. The cooldown is then taken per parameter.
        VitalLevel severity = assessment.verdict() == VitalAssessment.RED_ALERT ? VitalLevel.RED : VitalLevel.YELLOW;
        List<ParameterReading> admitted = new ArrayList<>();
        List<ParameterReading> held = new ArrayList<>();
        giveCooldownBackUnlessCommitted(inpatientId, admitted);
        // Step 8: every parameter of the verdict asks the cooldown "may I alert?". Those told no are only reported
        // as suppressed (silent update); if all are told no, nothing is stored.
        for (ParameterReading cause : assessment.causes()) {
            (suppression.admit(inpatientId, cause.parameter(), cause.level()) ? admitted : held).add(cause);
        }
        if (admitted.isEmpty()) {
            return outcome(sheet, Disposition.EVALUATED, assessment.verdict(), null, held, location, readings);
        }
        // Step 9: at least one parameter is allowed to alert, so store the alert and its parameters, then audit it.
        // read before storeAlert: taking the alert code clears the persistence context, which detaches lazy proxies
        var patient = inpatient.getHealthRecord().getPatient();
        AlertNotification alert = storeAlert(sheet, inpatient, ward, location, severity, admitted,
                patient.getPatientId(), patient.getFullName());
        return outcome(sheet, Disposition.EVALUATED, assessment.verdict(), alert, held, location, readings);
    }

    private static EvaluationOutcome outcome(VitalSignsRecord sheet, Disposition disposition,
                                             VitalAssessment verdict, AlertNotification alert,
                                             List<ParameterReading> held, BedLocation location,
                                             List<ParameterReading> readings) {
        return new EvaluationOutcome(sheet.getVitalsId(), sheet.getInpatientRecord().getInpatientId(), disposition,
                verdict, alert, held, location, sheet.getRecordedDateTime(), readings);
    }

    private List<ParameterReading> classify(VitalSignsRecord sheet) {
        List<ParameterReading> readings = new ArrayList<>();
        for (VitalParameter parameter : VitalParameter.values()) {
            var value = VitalSignsMapper.valueOf(sheet, parameter);
            VitalLevel level = value == null ? VitalLevel.MISSING : config.band(parameter).classify(value);
            readings.add(new ParameterReading(parameter, value, level));
        }
        return readings;
    }

    private void storeResults(VitalSignsRecord sheet, String inpatientId, List<ParameterReading> readings) {
        Instant now = clock.instant();
        resultRepository.saveAll(readings.stream().map(reading -> VitalParameterResult.builder()
                .resultId("vpr_" + UUID.randomUUID())
                .vitalsRecord(sheet)
                .inpatientId(inpatientId)
                .parameterName(reading.parameter().name())
                .measuredValue(reading.value())
                .thresholdLevel(reading.level().name())
                .measuredAt(sheet.getRecordedDateTime())
                .evaluatedAt(now)
                .build()).toList());
    }

    private AlertNotification storeAlert(VitalSignsRecord sheet, InpatientRecord inpatient, Department ward,
                                         BedLocation location, VitalLevel severity,
                                         List<ParameterReading> parameters, String patientCode,
                                         String patientName) {
        Instant now = clock.instant();
        // The alert code is taken first and clears the persistence context (the counter update uses
        // clearAutomatically), so sheet, inpatient and ward are detached from here on. They are only referenced by id
        // below; do not read a lazy field of them after this line.
        MedicalAlert alert = MedicalAlert.builder()
                .alertId("alr_" + UUID.randomUUID())
                .alertCode(codeGenerator.next(MonitoringConstants.ALERT_CODE_PREFIX))
                .vitalsRecord(sheet)
                .inpatientRecord(inpatient)
                .department(ward)
                .detectedTime(now)
                .severity(severity.name())
                .violatingParameters(String.join("; ", parameters.stream()
                        .map(reading -> reading.parameter().name() + "=" + reading.displayValue()).toList()))
                .patientLocation(location.label())
                .createdAt(now)
                .updatedAt(now)
                .build();
        alertRepository.save(alert);
        alertParameterRepository.saveAll(parameters.stream().map(reading -> MedicalAlertParameter.builder()
                .alertParamId("alp_" + UUID.randomUUID())
                .alert(alert)
                .parameterName(reading.parameter().name())
                .measuredValue(reading.displayValue())
                .thresholdLevel(reading.level().name())
                .createdAt(now)
                .build()).toList());
        audit.record(null, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_MEDICAL_ALERT, alert.getAlertId(),
                AuditJson.object()
                        .put("alertCode", alert.getAlertCode())
                        .put("severity", severity.name())
                        .put("vitalsId", sheet.getVitalsId())
                        .build());
        return new AlertNotification(alert.getAlertId(), alert.getAlertCode(), severity, sheet.getVitalsId(),
                inpatient.getInpatientId(), patientCode, patientName, location, now,
                List.copyOf(parameters));
    }

    /** The cooldowns taken for this alert are released if its transaction ends in anything but a commit. */
    private void giveCooldownBackUnlessCommitted(String inpatientId, List<ParameterReading> admitted) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    admitted.forEach(reading ->
                            suppression.release(inpatientId, reading.parameter(), reading.level()));
                }
            }
        });
    }

    private static Department wardOf(InpatientRecord inpatient) {
        return inpatient.getCurrentBed() != null
                ? inpatient.getCurrentBed().getDepartment()
                : inpatient.getAdmittingDepartment();
    }
}
