package com.hpms.entity.telemetry;

import com.hpms.entity.identity.MedicalStaff;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.outpatient.ClinicalEncounter;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Vital signs telemetry and triage measurements.
 */
@Entity
@Table(name = "vital_signs_record")
public class VitalSignsRecord {

    @Id
    @Column(name = "vitals_id", length = 50)
    private String vitalsId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "inpatient_id")
    private InpatientRecord inpatientRecord;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id")
    private ClinicalEncounter encounter;

    @Column(name = "measurement_context", nullable = false, length = 30)
    private String measurementContext;

    @Column(name = "recorded_date_time", nullable = false)
    private Instant recordedDateTime = Instant.now();

    @Column(name = "pulse_rate")
    private Integer pulseRate;

    @Column(name = "temperature", precision = 4, scale = 1)
    private BigDecimal temperature;

    @Column(name = "systolic_bp")
    private Integer systolicBp;

    @Column(name = "diastolic_bp")
    private Integer diastolicBp;

    @Column(name = "respiratory_rate")
    private Integer respiratoryRate;

    @Column(name = "spo2")
    private Integer spo2;

    @Column(name = "consciousness_level", nullable = false, length = 5)
    private String consciousnessLevel;

    @Column(name = "supplemental_oxygen", nullable = false)
    private Boolean supplementalOxygen = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_by")
    private MedicalStaff recordedBy;

    @Column(name = "completeness_status", length = 30)
    private String completenessStatus;

    @Column(name = "vitals_code", length = 50)
    private String vitalsCode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public VitalSignsRecord() {
    }

    public String getVitalsId() {
        return this.vitalsId;
    }

    public void setVitalsId(String vitalsId) {
        this.vitalsId = vitalsId;
    }

    public InpatientRecord getInpatientRecord() {
        return this.inpatientRecord;
    }

    public void setInpatientRecord(InpatientRecord inpatientRecord) {
        this.inpatientRecord = inpatientRecord;
    }

    public ClinicalEncounter getEncounter() {
        return this.encounter;
    }

    public void setEncounter(ClinicalEncounter encounter) {
        this.encounter = encounter;
    }

    public String getMeasurementContext() {
        return this.measurementContext;
    }

    public void setMeasurementContext(String measurementContext) {
        this.measurementContext = measurementContext;
    }

    public Instant getRecordedDateTime() {
        return this.recordedDateTime;
    }

    public void setRecordedDateTime(Instant recordedDateTime) {
        this.recordedDateTime = recordedDateTime;
    }

    public Integer getPulseRate() {
        return this.pulseRate;
    }

    public void setPulseRate(Integer pulseRate) {
        this.pulseRate = pulseRate;
    }

    public BigDecimal getTemperature() {
        return this.temperature;
    }

    public void setTemperature(BigDecimal temperature) {
        this.temperature = temperature;
    }

    public Integer getSystolicBp() {
        return this.systolicBp;
    }

    public void setSystolicBp(Integer systolicBp) {
        this.systolicBp = systolicBp;
    }

    public Integer getDiastolicBp() {
        return this.diastolicBp;
    }

    public void setDiastolicBp(Integer diastolicBp) {
        this.diastolicBp = diastolicBp;
    }

    public Integer getRespiratoryRate() {
        return this.respiratoryRate;
    }

    public void setRespiratoryRate(Integer respiratoryRate) {
        this.respiratoryRate = respiratoryRate;
    }

    public Integer getSpo2() {
        return this.spo2;
    }

    public void setSpo2(Integer spo2) {
        this.spo2 = spo2;
    }

    public String getConsciousnessLevel() {
        return this.consciousnessLevel;
    }

    public void setConsciousnessLevel(String consciousnessLevel) {
        this.consciousnessLevel = consciousnessLevel;
    }

    public Boolean getSupplementalOxygen() {
        return this.supplementalOxygen;
    }

    public void setSupplementalOxygen(Boolean supplementalOxygen) {
        this.supplementalOxygen = supplementalOxygen;
    }

    public MedicalStaff getRecordedBy() {
        return this.recordedBy;
    }

    public void setRecordedBy(MedicalStaff recordedBy) {
        this.recordedBy = recordedBy;
    }

    public String getCompletenessStatus() {
        return this.completenessStatus;
    }

    public void setCompletenessStatus(String completenessStatus) {
        this.completenessStatus = completenessStatus;
    }

    public String getVitalsCode() {
        return this.vitalsCode;
    }

    public void setVitalsCode(String vitalsCode) {
        this.vitalsCode = vitalsCode;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

}
