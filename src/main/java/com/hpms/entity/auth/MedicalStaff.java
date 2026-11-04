package com.hpms.entity.auth;

import lombok.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Hospital medical and administrative personnel profile.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "medical_staff")
public class MedicalStaff {

    @Id
    @Column(name = "staff_id", length = 50)
    private String staffId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    private UserAccount account;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(name = "gender", nullable = false, length = 10)
    private String gender;

    // PII columns hold ciphertext; *_hash are HMAC blind indexes, *_masked are display values.
    @Column(name = "citizen_id", length = 500)
    private String citizenId;

    @Column(name = "citizen_id_hash", length = 64)
    private String citizenIdHash;

    @Column(name = "citizen_id_masked", length = 20)
    private String citizenIdMasked;

    @Column(name = "phone_number", nullable = false, length = 500)
    private String phoneNumber;

    @Column(name = "phone_number_hash", length = 64)
    private String phoneNumberHash;

    @Column(name = "phone_number_masked", length = 20)
    private String phoneNumberMasked;

    @Column(name = "address", nullable = false)
    private String address;

    @Column(name = "role", nullable = false, length = 50)
    private String role;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_code")
    private Department department;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
