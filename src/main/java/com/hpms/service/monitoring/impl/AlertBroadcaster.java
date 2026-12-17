package com.hpms.service.monitoring.impl;

import com.hpms.constant.MonitoringConstants;
import com.hpms.dto.response.monitoring.AlertEvent;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.service.monitoring.AlertAcknowledgement;
import com.hpms.service.monitoring.AlertNotification;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.AlertReplayBuffer;
import com.hpms.service.monitoring.AlertStreamHub;
import com.hpms.service.monitoring.BedUpdatedNotification;
import com.hpms.service.monitoring.SheetVoidedNotification;
import com.hpms.service.monitoring.VitalsTelemetry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;

/**
 * Turns what the engine decided into SSE frames (UC-REC-05.3.a). An alert is numbered, kept in the ward's replay
 * buffer and only then sent, so a client that reconnects at any moment finds it either live or in the buffer. If Redis
 * cannot number or keep the alert it is still sent, without an id, and the client finds it later among the
 * unacknowledged ones.
 */
@Component
public class AlertBroadcaster implements AlertPublisher {

    private static final Logger log = LoggerFactory.getLogger(AlertBroadcaster.class);

    private final AlertReplayBuffer replayBuffer;
    private final AlertStreamHub alertStreamHub;
    private final MedicalAlertRepository alertRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AlertBroadcaster(AlertReplayBuffer replayBuffer, AlertStreamHub alertStreamHub, MedicalAlertRepository alertRepository,
                            ObjectMapper objectMapper, Clock clock) {
        this.replayBuffer = replayBuffer;
        this.alertStreamHub = alertStreamHub;
        this.alertRepository = alertRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public void publish(AlertNotification alert) {
        String ward = alert.location().departmentCode();
        Long sequence = null;
        try {
            sequence = replayBuffer.nextSequence();
        } catch (RuntimeException e) {
            log.error("Could not number alert {}: it is sent without an id", alert.alertCode(), e);
        }
        String json = objectMapper.writeValueAsString(AlertEvent.Alert.of(alert, sequence));
        if (sequence != null) {
            try {
                replayBuffer.append(ward, sequence, json, clock.instant());
                alertRepository.assignEventSequence(alert.alertId(), sequence);
            } catch (RuntimeException e) {
                log.error("Could not keep alert {} for replay", alert.alertCode(), e);
            }
        }
        alertStreamHub.broadcast(ward, sequence, MonitoringConstants.EVENT_CLINICAL_ALERT, json);
    }

    @Override
    public void publishTelemetry(VitalsTelemetry telemetry) {
        alertStreamHub.broadcast(telemetry.location().departmentCode(), null, MonitoringConstants.EVENT_VITALS_UPDATED,
                objectMapper.writeValueAsString(AlertEvent.Telemetry.of(telemetry)));
    }

    @Override
    public void publishAcknowledged(AlertAcknowledgement acknowledgement) {
        alertStreamHub.broadcast(acknowledgement.departmentCode(), null, MonitoringConstants.EVENT_ALERT_ACKNOWLEDGED,
                objectMapper.writeValueAsString(AlertEvent.Acknowledged.of(acknowledgement)));
    }

    @Override
    public void publishBedUpdated(BedUpdatedNotification bed) {
        alertStreamHub.broadcast(bed.departmentCode(), null, MonitoringConstants.EVENT_BED_UPDATED,
                objectMapper.writeValueAsString(AlertEvent.BedUpdated.of(bed)));
    }

    @Override
    public void publishVoided(SheetVoidedNotification voided) {
        alertStreamHub.broadcast(voided.location().departmentCode(), null, MonitoringConstants.EVENT_VITALS_VOIDED,
                objectMapper.writeValueAsString(AlertEvent.Voided.of(voided)));
    }
}
