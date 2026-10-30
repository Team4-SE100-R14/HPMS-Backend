package com.hpms.entity.inpatient;

import com.hpms.entity.catalog.Department;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Hospital physical bed inventory.
 */
@Entity
@Table(name = "bed")
public class Bed {

    @Id
    @Column(name = "bed_id", length = 50)
    private String bedId;

    @Column(name = "room_number", nullable = false, length = 50)
    private String roomNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_code", nullable = false)
    private Department department;

    @Column(name = "bed_status", nullable = false, length = 30)
    private String bedStatus = "AVAILABLE";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public Bed() {
    }

    public String getBedId() {
        return this.bedId;
    }

    public void setBedId(String bedId) {
        this.bedId = bedId;
    }

    public String getRoomNumber() {
        return this.roomNumber;
    }

    public void setRoomNumber(String roomNumber) {
        this.roomNumber = roomNumber;
    }

    public Department getDepartment() {
        return this.department;
    }

    public void setDepartment(Department department) {
        this.department = department;
    }

    public String getBedStatus() {
        return this.bedStatus;
    }

    public void setBedStatus(String bedStatus) {
        this.bedStatus = bedStatus;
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
