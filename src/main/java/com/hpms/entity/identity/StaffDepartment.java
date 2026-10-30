package com.hpms.entity.identity;

import com.hpms.entity.catalog.Department;

import jakarta.persistence.*;

/**
 * Cross-reference mapping staff to departments.
 */
@Entity
@Table(name = "staff_department")
public class StaffDepartment {

    @Id
    @Column(name = "id", length = 50)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_code", nullable = false)
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "staff_id", nullable = false)
    private MedicalStaff staff;

    public StaffDepartment() {
    }

    public String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Department getDepartment() {
        return this.department;
    }

    public void setDepartment(Department department) {
        this.department = department;
    }

    public MedicalStaff getStaff() {
        return this.staff;
    }

    public void setStaff(MedicalStaff staff) {
        this.staff = staff;
    }

}
