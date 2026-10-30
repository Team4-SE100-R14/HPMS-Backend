package com.hpms.entity.paraclinical;

import lombok.*;
import jakarta.persistence.*;

/**
 * Paraclinical laboratory and diagnostic imaging service catalog.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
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

    @Builder.Default
    @Column(name = "requires_media_attachment", nullable = false)
    private Boolean requiresMediaAttachment = false;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;
}
