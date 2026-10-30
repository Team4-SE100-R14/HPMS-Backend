package com.hpms.entity.paraclinical;

import jakarta.persistence.*;

/**
 * Paraclinical laboratory and diagnostic imaging service catalog.
 */
@Entity
@Table(name = "paraclinical_service")
public class ParaclinicalService {

    @Id
    @Column(name = "service_code", length = 50)
    private String serviceCode;

    @Column(name = "service_name", nullable = false)
    private String serviceName;

    @Column(name = "service_type", nullable = false, length = 50)
    private String serviceType;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "requires_media_attachment", nullable = false)
    private Boolean requiresMediaAttachment = false;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public ParaclinicalService() {
    }

    public String getServiceCode() {
        return this.serviceCode;
    }

    public void setServiceCode(String serviceCode) {
        this.serviceCode = serviceCode;
    }

    public String getServiceName() {
        return this.serviceName;
    }

    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    public String getServiceType() {
        return this.serviceType;
    }

    public void setServiceType(String serviceType) {
        this.serviceType = serviceType;
    }

    public String getDescription() {
        return this.description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Boolean getRequiresMediaAttachment() {
        return this.requiresMediaAttachment;
    }

    public void setRequiresMediaAttachment(Boolean requiresMediaAttachment) {
        this.requiresMediaAttachment = requiresMediaAttachment;
    }

    public Boolean getIsActive() {
        return this.isActive;
    }

    public void setIsActive(Boolean isActive) {
        this.isActive = isActive;
    }

}
