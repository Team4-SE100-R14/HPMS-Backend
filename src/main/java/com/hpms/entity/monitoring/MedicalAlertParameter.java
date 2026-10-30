package com.hpms.entity.monitoring;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Physiological threshold breach parameters snapshot.
 */
@Entity
@Table(name = "medical_alert_parameter")
public class MedicalAlertParameter {

    @Id
    @Column(name = "alert_param_id", length = 50)
    private String alertParamId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alert_id", nullable = false)
    private MedicalAlert alert;

    @Column(name = "parameter_name", nullable = false, length = 50)
    private String parameterName;

    @Column(name = "measured_value", nullable = false, length = 50)
    private String measuredValue;

    @Column(name = "threshold_level", nullable = false, length = 20)
    private String thresholdLevel;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public MedicalAlertParameter() {
    }

    public String getAlertParamId() {
        return this.alertParamId;
    }

    public void setAlertParamId(String alertParamId) {
        this.alertParamId = alertParamId;
    }

    public MedicalAlert getAlert() {
        return this.alert;
    }

    public void setAlert(MedicalAlert alert) {
        this.alert = alert;
    }

    public String getParameterName() {
        return this.parameterName;
    }

    public void setParameterName(String parameterName) {
        this.parameterName = parameterName;
    }

    public String getMeasuredValue() {
        return this.measuredValue;
    }

    public void setMeasuredValue(String measuredValue) {
        this.measuredValue = measuredValue;
    }

    public String getThresholdLevel() {
        return this.thresholdLevel;
    }

    public void setThresholdLevel(String thresholdLevel) {
        this.thresholdLevel = thresholdLevel;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
