package com.hpms.service.monitoring.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.response.monitoring.AlertEvent;
import com.hpms.dto.response.monitoring.MedicalAlertResponse;
import com.hpms.entity.monitoring.MedicalAlert;
import com.hpms.entity.monitoring.MedicalAlertParameter;
import com.hpms.enums.AlertStatus;
import com.hpms.exception.AlertErrorCode;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.monitoring.MedicalAlertParameterRepository;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.service.monitoring.AlertAcknowledgement;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.MedicalAlertService;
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
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Lists what a ward has not taken over and lets a nurse or doctor take an alert over. The take-over is one
 * conditional update, so concurrent callers cannot overwrite one another, and only the winner is audited and
 * announced to the other screens (after the commit).
 */
@Service
public class MedicalAlertServiceImpl implements MedicalAlertService {

    private static final Logger log = LoggerFactory.getLogger(MedicalAlertServiceImpl.class);

    private final MedicalAlertRepository alertRepository;
    private final MedicalAlertParameterRepository parameterRepository;
    private final MedicalStaffRepository staffRepository;
    private final AccountAuditRecorder audit;
    private final AlertPublisher publisher;
    private final Clock clock;

    public MedicalAlertServiceImpl(MedicalAlertRepository alertRepository,
                                   MedicalAlertParameterRepository parameterRepository,
                                   MedicalStaffRepository staffRepository, AccountAuditRecorder audit,
                                   AlertPublisher publisher, Clock clock) {
        this.alertRepository = alertRepository;
        this.parameterRepository = parameterRepository;
        this.staffRepository = staffRepository;
        this.audit = audit;
        this.publisher = publisher;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MedicalAlertResponse> unacknowledged(Collection<String> wards) {
        if (wards == null || wards.isEmpty()) {
            return List.of();
        }
        List<MedicalAlert> found = alertRepository.findByWardsAndStatus(wards, AlertStatus.TRIGGERED.name(),
                PageRequest.of(0, MonitoringConstants.UNACKNOWLEDGED_LIMIT));
        return toResponses(found);
    }

    @Override
    @Transactional
    public MedicalAlertResponse acknowledge(String alertId, String actorUserId, Collection<String> wards) {
        String staffId = staffRepository.findStaffIdByAccountId(actorUserId)
                .orElseThrow(() -> new AppException(SystemErrorCode.FORBIDDEN));
        MedicalAlert alert = alertRepository.findDetailById(alertId)
                .filter(found -> wards != null && wards.contains(found.getDepartment().getDepartmentCode()))
                .orElseThrow(() -> new AppException(AlertErrorCode.ALERT_NOT_FOUND));

        Instant now = clock.instant();
        int won = alertRepository.acknowledgeIfTriggered(alertId, staffRepository.getReferenceById(staffId), now);
        if (won == 1) {
            audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_MEDICAL_ALERT, alertId,
                    AuditJson.object()
                            .put("alertCode", alert.getAlertCode())
                            .change("status", AlertStatus.TRIGGERED.name(), AlertStatus.ACKNOWLEDGED.name())
                            .build());
            announceAfterCommit(new AlertAcknowledgement(alertId, alert.getAlertCode(),
                    alert.getDepartment().getDepartmentCode(), now, staffId));
        }
        // read back, so the caller sees the alert as the winner left it, whoever that was
        return toResponses(List.of(alertRepository.findDetailById(alertId)
                .orElseThrow(() -> new AppException(AlertErrorCode.ALERT_NOT_FOUND)))).getFirst();
    }

    private void announceAfterCommit(AlertAcknowledgement acknowledgement) {
        Runnable announce = () -> {
            try {
                publisher.publishAcknowledged(acknowledgement);
            } catch (RuntimeException e) {
                log.error("Could not announce the take-over of alert {}", acknowledgement.alertCode(), e);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    announce.run();
                }
            });
        } else {
            announce.run();
        }
    }

    private List<MedicalAlertResponse> toResponses(List<MedicalAlert> alerts) {
        if (alerts.isEmpty()) {
            return List.of();
        }
        Map<String, List<AlertEvent.Parameter>> parameters = parameterRepository
                .findByAlertAlertIdInOrderByParameterName(alerts.stream().map(MedicalAlert::getAlertId).toList())
                .stream().collect(Collectors.groupingBy(parameter -> parameter.getAlert().getAlertId(),
                        Collectors.mapping(MedicalAlertServiceImpl::toParameter, Collectors.toList())));
        return alerts.stream().map(alert -> {
            var patient = alert.getInpatientRecord().getHealthRecord().getPatient();
            return new MedicalAlertResponse(alert.getAlertId(), alert.getAlertCode(), alert.getSeverity(),
                    alert.getProcessingStatus(), alert.getVitalsRecord().getVitalsId(),
                    alert.getInpatientRecord().getInpatientId(), patient.getPatientId(), patient.getFullName(),
                    alert.getDepartment().getDepartmentCode(), alert.getPatientLocation(), alert.getDetectedTime(),
                    alert.getEventSequence(), alert.getAcknowledgedAt(),
                    alert.getHandledByStaff() == null ? null : alert.getHandledByStaff().getStaffId(),
                    parameters.getOrDefault(alert.getAlertId(), List.of()),
                    alert.getVitalsRecord().getVoidedAt() != null);
        }).toList();
    }

    private static AlertEvent.Parameter toParameter(MedicalAlertParameter parameter) {
        return new AlertEvent.Parameter(parameter.getParameterName(), parameter.getMeasuredValue(),
                parameter.getThresholdLevel());
    }
}
