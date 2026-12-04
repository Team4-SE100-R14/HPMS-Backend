package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.request.monitoring.VoidVitalsRequest;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.monitoring.MedicalAlert;
import com.hpms.entity.monitoring.MedicalAlertParameter;
import com.hpms.entity.monitoring.VitalParameterResult;
import com.hpms.entity.monitoring.VitalSignsRecord;
import com.hpms.enums.InpatientStatus;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.exception.VitalSignErrorCode;
import com.hpms.mapper.VitalSignsMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.repository.monitoring.VitalParameterResultRepository;
import com.hpms.repository.monitoring.VitalSignsRecordRepository;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.AlertSuppression;
import com.hpms.service.monitoring.SheetVoidedNotification;
import com.hpms.service.monitoring.VitalSignsVoidService;
import com.hpms.service.monitoring.WardScope;
import com.hpms.service.monitoring.rule.ParameterReading;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The void is one transaction: the sheet is locked, marked, audited and its effects on alerting are worked out; what
 * touches Redis and the dashboard happens only after the commit, so a rollback leaves neither changed.
 *
 * <p><b>The cooldown.</b> A sheet that raised an alert started a cooldown for each parameter in it. Voiding the sheet
 * ends that cooldown, but only for a parameter whose newest alert is this sheet's: if a later sheet has alerted the
 * same parameter since, the cooldown now belongs to that one and stays.
 */
@Service
public class VitalSignsVoidServiceImpl implements VitalSignsVoidService {

    private static final Logger log = LoggerFactory.getLogger(VitalSignsVoidServiceImpl.class);

    private final VitalSignsRecordRepository vitalsRepository;
    private final VitalParameterResultRepository resultRepository;
    private final MedicalAlertRepository alertRepository;
    private final MedicalAlertParameterRepository alertParameterRepository;
    private final MedicalStaffRepository staffRepository;
    private final AlertSuppression suppression;
    private final AlertPublisher publisher;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public VitalSignsVoidServiceImpl(VitalSignsRecordRepository vitalsRepository,
                                     VitalParameterResultRepository resultRepository,
                                     MedicalAlertRepository alertRepository,
                                     MedicalAlertParameterRepository alertParameterRepository,
                                     MedicalStaffRepository staffRepository, AlertSuppression suppression,
                                     AlertPublisher publisher, AccountAuditRecorder audit, Clock clock) {
        this.vitalsRepository = vitalsRepository;
        this.resultRepository = resultRepository;
        this.alertRepository = alertRepository;
        this.alertParameterRepository = alertParameterRepository;
        this.staffRepository = staffRepository;
        this.suppression = suppression;
        this.publisher = publisher;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public VitalSignsResponse voidSheet(String vitalsId, VoidVitalsRequest request, String actorUserId,
                                        Collection<String> wards) {
        String staffId = staffRepository.findStaffIdByAccountId(actorUserId)
                .orElseThrow(() -> new AppException(SystemErrorCode.FORBIDDEN));
        // Step 1: the reason is required (5 to 255 characters once the surrounding blanks are removed).
        String reason = request.reason().strip();
        if (reason.length() < MonitoringConstants.MIN_VOID_REASON_LENGTH) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Lý do hủy phải có ít nhất " + MonitoringConstants.MIN_VOID_REASON_LENGTH + " ký tự");
        }

        // Step 2a: lock the sheet row, so two people voiding it at the same moment cannot both succeed. A sheet of
        // another ward is answered "not found" so nothing is revealed about it.
        VitalSignsRecord sheet = vitalsRepository.findByIdForUpdate(vitalsId)
                .orElseThrow(() -> new AppException(VitalSignErrorCode.VITAL_SIGN_NOT_FOUND));
        InpatientRecord inpatient = sheet.getInpatientRecord();
        if (inpatient == null || !WardScope.isVisible(inpatient, wards)) {
            throw new AppException(VitalSignErrorCode.VITAL_SIGN_NOT_FOUND);
        }
        // Step 2b: a sheet can be voided only once.
        if (sheet.getVoidedAt() != null) {
            throw new AppException(VitalSignErrorCode.VITAL_SIGN_ALREADY_VOIDED);
        }
        // Step 2c: the record is locked once the patient is discharged.
        if (!InpatientStatus.UNDER_TREATMENT.is(inpatient.getStatus())) {
            throw new AppException(VitalSignErrorCode.VITAL_SIGN_VOID_NOT_ALLOWED);
        }

        // Step 3: mark the sheet. It is never edited or deleted; a database trigger allows only these three columns.
        Instant now = clock.instant();
        sheet.setVoidedAt(now);
        sheet.setVoidedBy(staffRepository.getReferenceById(staffId));
        sheet.setVoidReason(reason);
        vitalsRepository.saveAndFlush(sheet);

        String inpatientId = inpatient.getInpatientId();
        // Step 4: the alerts of this sheet stay open, but a cooldown they started ends if no later alert owns it.
        List<MedicalAlert> alerts = alertRepository.findByVitalsRecordVitalsId(vitalsId);
        Set<VitalParameter> parametersToReset = parametersWhoseCooldownEnds(inpatientId, alerts);

        // Step 5: audit the void (who, which sheet, why). The measured values are never written to the audit log.
        audit.record(actorUserId, AuditConstants.ACTION_CANCEL, AuditConstants.ENTITY_VITAL_SIGNS, vitalsId,
                AuditJson.object()
                        .put("vitalsCode", sheet.getVitalsCode())
                        .put("inpatientId", inpatientId)
                        .put("reason", reason)
                        .put("alertCodes", alerts.stream().map(MedicalAlert::getAlertCode).toList())
                        .build());

        // Step 6: work out what the dashboard must show now (the newest valid sheet, or nothing).
        SheetVoidedNotification notification = notification(sheet, inpatient, alerts, now);
        // Step 7: only after the commit: end the cooldowns and tell the ward, so a rollback leaves nothing changed
        // outside the database.
        afterCommit(() -> {
            parametersToReset.forEach(parameter -> suppression.reset(inpatientId, parameter));
            try {
                publisher.publishVoided(notification);
            } catch (RuntimeException e) {
                log.error("Could not announce the void of sheet {}", sheet.getVitalsCode(), e);
            }
        });
        return VitalSignsMapper.toResponse(sheet);
    }

    /** The parameters of the sheet's alerts for which no later alert has been raised. */
    private Set<VitalParameter> parametersWhoseCooldownEnds(String inpatientId, List<MedicalAlert> alerts) {
        Set<VitalParameter> parameters = new LinkedHashSet<>();
        if (alerts.isEmpty()) {
            return parameters;
        }
        List<String> alertIds = alerts.stream().map(MedicalAlert::getAlertId).toList();
        for (MedicalAlertParameter breached : alertParameterRepository.findByAlertAlertIdInOrderByParameterName(alertIds)) {
            List<String> newest = alertParameterRepository.latestAlertIds(inpatientId, breached.getParameterName(),
                    PageRequest.of(0, 1));
            if (!newest.isEmpty() && alertIds.contains(newest.getFirst())) {
                parameters.add(VitalParameter.valueOf(breached.getParameterName()));
            }
        }
        return parameters;
    }

    private SheetVoidedNotification notification(VitalSignsRecord voided, InpatientRecord inpatient,
                                                 List<MedicalAlert> alerts, Instant now) {
        VitalSignsRecord current = vitalsRepository.findValidByInpatient(inpatient.getInpatientId(),
                PageRequest.of(0, 1)).stream().findFirst().orElse(null);
        List<ParameterReading> readings = current == null ? List.of() : readingsOf(current);
        return new SheetVoidedNotification(voided.getVitalsId(), inpatient.getInpatientId(),
                WardScope.locationOf(inpatient), now, alerts.stream().map(MedicalAlert::getAlertId).toList(),
                current == null ? null : current.getVitalsId(),
                current == null ? null : current.getRecordedDateTime(), readings);
    }

    /** The stored levels of a sheet in the fixed order of the parameters; empty if it was never evaluated. */
    private List<ParameterReading> readingsOf(VitalSignsRecord sheet) {
        List<ParameterReading> readings = new ArrayList<>();
        for (VitalParameterResult result : resultRepository.findByVitalsRecordVitalsId(sheet.getVitalsId())) {
            readings.add(new ParameterReading(VitalParameter.valueOf(result.getParameterName()),
                    result.getMeasuredValue(), VitalLevel.valueOf(result.getThresholdLevel())));
        }
        readings.sort(Comparator.comparing(reading -> reading.parameter().ordinal()));
        return readings;
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
