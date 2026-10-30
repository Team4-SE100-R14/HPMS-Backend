package com.hpms.entity.paraclinical;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Paraclinical laboratory/imaging test order sheet.
 */
@Entity
@Table(name = "paraclinical_order")
public class ParaclinicalOrder {

    @Id
    @Column(name = "order_id", length = 50)
    private String orderId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "encounter_id", nullable = false, unique = true)
    private ClinicalEncounter encounter;

    @Column(name = "order_date_time", nullable = false)
    private Instant orderDateTime = Instant.now();

    @Column(name = "provisional_diagnosis", length = 500)
    private String provisionalDiagnosis;

    @Column(name = "overall_status", nullable = false, length = 30)
    private String overallStatus = "PENDING";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ordered_by")
    private MedicalStaff orderedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public ParaclinicalOrder() {
    }

    public String getOrderId() {
        return this.orderId;
    }

    public void setOrderId(String orderId) {
        this.orderId = orderId;
    }

    public ClinicalEncounter getEncounter() {
        return this.encounter;
    }

    public void setEncounter(ClinicalEncounter encounter) {
        this.encounter = encounter;
    }

    public Instant getOrderDateTime() {
        return this.orderDateTime;
    }

    public void setOrderDateTime(Instant orderDateTime) {
        this.orderDateTime = orderDateTime;
    }

    public String getProvisionalDiagnosis() {
        return this.provisionalDiagnosis;
    }

    public void setProvisionalDiagnosis(String provisionalDiagnosis) {
        this.provisionalDiagnosis = provisionalDiagnosis;
    }

    public String getOverallStatus() {
        return this.overallStatus;
    }

    public void setOverallStatus(String overallStatus) {
        this.overallStatus = overallStatus;
    }

    public MedicalStaff getOrderedBy() {
        return this.orderedBy;
    }

    public void setOrderedBy(MedicalStaff orderedBy) {
        this.orderedBy = orderedBy;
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
