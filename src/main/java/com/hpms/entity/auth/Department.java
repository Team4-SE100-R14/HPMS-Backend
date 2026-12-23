package com.hpms.entity.auth;

import lombok.*;
import jakarta.persistence.*;

/**
 * Hospital clinical and administrative department master.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "department")
public class Department {

    @Id
    @Column(name = "department_code", length = 50)
    private String departmentCode;

    @Column(name = "department_name", nullable = false)
    private String departmentName;

    @Column(name = "department_type", nullable = false, length = 50)
    private String departmentType;

    @Builder.Default
    @Column(name = "has_beds", nullable = false)
    private Boolean hasBeds = false;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;
}
