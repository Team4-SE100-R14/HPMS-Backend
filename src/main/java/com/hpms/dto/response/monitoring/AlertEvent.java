package com.hpms.dto.response.monitoring;

import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.service.monitoring.AlertAcknowledgement;
import com.hpms.service.monitoring.AlertNotification;
import com.hpms.service.monitoring.BedLocation;
import com.hpms.service.monitoring.BedUpdatedNotification;
import com.hpms.service.monitoring.SheetVoidedNotification;
import com.hpms.service.monitoring.VitalsTelemetry;
import com.hpms.service.monitoring.rule.ParameterReading;

import java.time.Instant;
import java.util.List;

/**
 * The data of the frames of the alert stream. They name the patient (name and code, as the banner must) and the bed,
 * and never carry an identity number, a phone number, an insurance number or an address.
 */
public final class AlertEvent {

    private AlertEvent() {
    }

    /** One parameter of a frame; {@code value} is null for a parameter that was not measured. */
    public record Parameter(String parameter, String value, String level) {

        static Parameter of(ParameterReading reading) {
            return new Parameter(reading.parameter().name(), reading.displayValue(), reading.level().name());
        }
    }

    /** {@code CLINICAL_ALERT}: opens a banner; {@code sequence} is also the id of the frame. */
    public record Alert(Long sequence, String alertId, String alertCode, String severity, String vitalsId,
                        String inpatientId, String patientCode, String patientName, String department,
                        String room, String bed, String location, Instant detectedAt, boolean raisesPriority,
                        List<Parameter> parameters) {

        public static Alert of(AlertNotification alert, Long sequence) {
            BedLocation where = alert.location();
            return new Alert(sequence, alert.alertId(), alert.alertCode(), alert.severity().name(),
                    alert.vitalsId(), alert.inpatientId(), alert.patientCode(), alert.patientName(),
                    where.departmentCode(), where.roomNumber(), where.bedId(), where.label(), alert.detectedAt(),
                    alert.raisesPriority(), alert.parameters().stream().map(Parameter::of).toList());
        }
    }

    /** {@code VITALS_UPDATED}: new values for the bed card, no banner, no id. */
    public record Telemetry(String vitalsId, String inpatientId, String department, String room, String bed,
                            Instant measuredAt, List<Parameter> readings, List<String> suppressed) {

        public static Telemetry of(VitalsTelemetry telemetry) {
            BedLocation where = telemetry.location();
            return new Telemetry(telemetry.vitalsId(), telemetry.inpatientId(), where.departmentCode(),
                    where.roomNumber(), where.bedId(), telemetry.measuredAt(),
                    telemetry.readings().stream().map(Parameter::of).toList(),
                    telemetry.suppressed().stream().map(reading -> reading.parameter().name()).toList());
        }
    }

    /** {@code ALERT_ACKNOWLEDGED}: the banner of this alert can be closed, no id. */
    public record Acknowledged(String alertId, String alertCode, String department, Instant acknowledgedAt,
                               String acknowledgedByStaffId) {

        public static Acknowledged of(AlertAcknowledgement acknowledgement) {
            return new Acknowledged(acknowledgement.alertId(), acknowledgement.alertCode(),
                    acknowledgement.departmentCode(), acknowledgement.acknowledgedAt(),
                    acknowledgement.acknowledgedByStaffId());
        }
    }

    /** The newest valid sheet after a void; {@code readings} is empty when it was never evaluated. */
    public record Current(String vitalsId, Instant measuredAt, List<Parameter> readings) {
    }

    /** {@code VITALS_VOIDED}: a sheet was voided, no id. {@code current} is null when no valid sheet is left. */
    public record Voided(String vitalsId, String inpatientId, String department, String room, String bed,
                         Instant voidedAt, List<String> alertIds, Current current) {

        public static Voided of(SheetVoidedNotification voided) {
            BedLocation where = voided.location();
            Current current = voided.currentVitalsId() == null ? null : new Current(voided.currentVitalsId(),
                    voided.currentMeasuredAt(), voided.current().stream().map(Parameter::of).toList());
            return new Voided(voided.vitalsId(), voided.inpatientId(), where.departmentCode(), where.roomNumber(),
                    where.bedId(), voided.voidedAt(), voided.alertIds(), current);
        }
    }

    /** {@code BED_UPDATED}: the card of a bed as {@code GET /beds} shows it, no id. */
    public record BedUpdated(String department, BedCardResponse card) {

        public static BedUpdated of(BedUpdatedNotification bed) {
            return new BedUpdated(bed.departmentCode(), bed.card());
        }
    }

    /** {@code RESYNC}: the replay may be incomplete, read {@code /alerts/unacknowledged}. */
    public record Resync(String reason) {
    }
}
