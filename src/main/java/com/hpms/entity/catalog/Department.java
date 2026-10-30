package com.hpms.entity.catalog;

import jakarta.persistence.*;

/**
 * Hospital clinical and administrative department master.
 */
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

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    public Department() {
    }

    public String getDepartmentCode() {
        return this.departmentCode;
    }

    public void setDepartmentCode(String departmentCode) {
        this.departmentCode = departmentCode;
    }

    public String getDepartmentName() {
        return this.departmentName;
    }

    public void setDepartmentName(String departmentName) {
        this.departmentName = departmentName;
    }

    public String getDepartmentType() {
        return this.departmentType;
    }

    public void setDepartmentType(String departmentType) {
        this.departmentType = departmentType;
    }

    public Boolean getIsActive() {
        return this.isActive;
    }

    public void setIsActive(Boolean isActive) {
        this.isActive = isActive;
    }

}
