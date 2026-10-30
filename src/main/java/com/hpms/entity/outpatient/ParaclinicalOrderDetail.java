package com.hpms.entity.outpatient;

import com.hpms.entity.catalog.ParaclinicalService;
import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Individual test service item within a paraclinical order.
 */
@Entity
@Table(name = "paraclinical_order_detail")
public class ParaclinicalOrderDetail {

    @Id
    @Column(name = "detail_id", length = 50)
    private String detailId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private ParaclinicalOrder order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_code", nullable = false)
    private ParaclinicalService service;

    @Column(name = "service_type", nullable = false, length = 50)
    private String serviceType;

    @Column(name = "quantitative_result")
    private String quantitativeResult;

    @Column(name = "qualitative_conclusion", columnDefinition = "TEXT")
    private String qualitativeConclusion;

    @Column(name = "detail_status", nullable = false, length = 30)
    private String detailStatus = "PENDING";

    @Column(name = "completed_time")
    private Instant completedTime;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "technician_id")
    private MedicalStaff technician;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public ParaclinicalOrderDetail() {
    }

    public String getDetailId() {
        return this.detailId;
    }

    public void setDetailId(String detailId) {
        this.detailId = detailId;
    }

    public ParaclinicalOrder getOrder() {
        return this.order;
    }

    public void setOrder(ParaclinicalOrder order) {
        this.order = order;
    }

    public ParaclinicalService getService() {
        return this.service;
    }

    public void setService(ParaclinicalService service) {
        this.service = service;
    }

    public String getServiceType() {
        return this.serviceType;
    }

    public void setServiceType(String serviceType) {
        this.serviceType = serviceType;
    }

    public String getQuantitativeResult() {
        return this.quantitativeResult;
    }

    public void setQuantitativeResult(String quantitativeResult) {
        this.quantitativeResult = quantitativeResult;
    }

    public String getQualitativeConclusion() {
        return this.qualitativeConclusion;
    }

    public void setQualitativeConclusion(String qualitativeConclusion) {
        this.qualitativeConclusion = qualitativeConclusion;
    }

    public String getDetailStatus() {
        return this.detailStatus;
    }

    public void setDetailStatus(String detailStatus) {
        this.detailStatus = detailStatus;
    }

    public Instant getCompletedTime() {
        return this.completedTime;
    }

    public void setCompletedTime(Instant completedTime) {
        this.completedTime = completedTime;
    }

    public MedicalStaff getTechnician() {
        return this.technician;
    }

    public void setTechnician(MedicalStaff technician) {
        this.technician = technician;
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
