package com.hpms.entity.auth;

import com.hpms.entity.converter.PiiStringConverter;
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

    // PII columns hold ciphertext and *_hash are HMAC blind indexes. Nothing in the clear is derived from them.
    @Column(name = "citizen_id", length = 500)
    private String citizenId;

    @Column(name = "citizen_id_hash", length = 64)
    private String citizenIdHash;

    @Column(name = "phone_number", nullable = false, length = 500)
    private String phoneNumber;

    @Column(name = "phone_number_hash", length = 64)
    private String phoneNumberHash;

    /** Encrypted at rest by {@link PiiStringConverter}; the entity holds the plaintext. */
    @Convert(converter = PiiStringConverter.class)
    @Column(name = "address", nullable = false, length = 500)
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
