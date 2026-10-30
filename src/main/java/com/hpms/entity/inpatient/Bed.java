package com.hpms.entity.inpatient;

import lombok.*;
import com.hpms.entity.auth.Department;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Hospital physical bed inventory.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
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

    @Builder.Default
    @Column(name = "bed_status", nullable = false, length = 30)
    private String bedStatus = "AVAILABLE";

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
