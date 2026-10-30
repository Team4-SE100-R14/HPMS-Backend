package com.hpms.entity.telemetry;

import com.hpms.entity.catalog.Department;
import com.hpms.entity.identity.MedicalStaff;
import com.hpms.entity.inpatient.InpatientRecord;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Real-time critical physiological emergency alert incident.
 */
@Entity
@Table(name = "medical_alert")
public class MedicalAlert {

    @Id
    @Column(name = "alert_id", length = 50)
    private String alertId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vitals_id", nullable = false)
    private VitalSignsRecord vitalsRecord;

    @Column(name = "detected_time", nullable = false)
    private Instant detectedTime = Instant.now();

    @Column(name = "severity", nullable = false, length = 20)
    private String severity;

    @Column(name = "violating_parameters", columnDefinition = "TEXT")
    private String violatingParameters;

    @Column(name = "patient_location")
    private String patientLocation;

    @Column(name = "notification_channel", length = 50)
    private String notificationChannel = "SSE";

    @Column(name = "processing_status", nullable = false, length = 30)
    private String processingStatus = "TRIGGERED";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "handled_by_staff_id")
    private MedicalStaff handledByStaff;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inpatient_id")
    private InpatientRecord inpatientRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_code")
    private Department department;

    @Column(name = "alert_code", length = 50)
    private String alertCode;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public MedicalAlert() {
    }

    public String getAlertId() {
        return this.alertId;
    }

    public void setAlertId(String alertId) {
        this.alertId = alertId;
    }

    public VitalSignsRecord getVitalsRecord() {
        return this.vitalsRecord;
    }

    public void setVitalsRecord(VitalSignsRecord vitalsRecord) {
        this.vitalsRecord = vitalsRecord;
    }

    public Instant getDetectedTime() {
        return this.detectedTime;
    }

    public void setDetectedTime(Instant detectedTime) {
        this.detectedTime = detectedTime;
    }

    public String getSeverity() {
        return this.severity;
    }

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    public String getViolatingParameters() {
        return this.violatingParameters;
    }

    public void setViolatingParameters(String violatingParameters) {
        this.violatingParameters = violatingParameters;
    }

    public String getPatientLocation() {
        return this.patientLocation;
    }

    public void setPatientLocation(String patientLocation) {
        this.patientLocation = patientLocation;
    }

    public String getNotificationChannel() {
        return this.notificationChannel;
    }

    public void setNotificationChannel(String notificationChannel) {
        this.notificationChannel = notificationChannel;
    }

    public String getProcessingStatus() {
        return this.processingStatus;
    }

    public void setProcessingStatus(String processingStatus) {
        this.processingStatus = processingStatus;
    }

    public MedicalStaff getHandledByStaff() {
        return this.handledByStaff;
    }

    public void setHandledByStaff(MedicalStaff handledByStaff) {
        this.handledByStaff = handledByStaff;
    }

    public Instant getAcknowledgedAt() {
        return this.acknowledgedAt;
    }

    public void setAcknowledgedAt(Instant acknowledgedAt) {
        this.acknowledgedAt = acknowledgedAt;
    }

    public InpatientRecord getInpatientRecord() {
        return this.inpatientRecord;
    }

    public void setInpatientRecord(InpatientRecord inpatientRecord) {
        this.inpatientRecord = inpatientRecord;
    }

    public Department getDepartment() {
        return this.department;
    }

    public void setDepartment(Department department) {
        this.department = department;
    }

    public String getAlertCode() {
        return this.alertCode;
    }

    public void setAlertCode(String alertCode) {
        this.alertCode = alertCode;
    }

    public Instant getResolvedAt() {
        return this.resolvedAt;
    }

    public void setResolvedAt(Instant resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return this.updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

}
