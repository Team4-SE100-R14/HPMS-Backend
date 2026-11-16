package com.hpms.entity.patient;

import lombok.*;
import com.hpms.entity.auth.UserAccount;
import com.hpms.converter.PiiStringConverter;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import com.hpms.util.VietnameseText;

/**
 * Patient master demographic profile.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "patient")
public class Patient {

    @Id
    @Column(name = "patient_id", length = 50)
    private String patientId;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    /** Lower case, accent-free copy of {@code fullName} for searching; kept in step by {@link #updateSearchColumns()}. */
    @Column(name = "full_name_search", length = 100)
    private String fullNameSearch;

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
    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "health_insurance_number", length = 500)
    private String healthInsuranceNumber;

    @Column(name = "health_insurance_number_hash", length = 64)
    private String healthInsuranceNumberHash;

    @Column(name = "emergency_contact_name", nullable = false, length = 100)
    private String emergencyContactName;

    @Column(name = "emergency_contact_phone", nullable = false, length = 500)
    private String emergencyContactPhone;

    @Builder.Default
    @Column(name = "registration_date", nullable = false)
    private LocalDate registrationDate = LocalDate.now();

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private UserAccount user;

    /** Created for a Code Red visit: the name, date of birth and phone number are placeholders until completed. */
    @Builder.Default
    @Column(name = "is_temporary", nullable = false)
    private Boolean isTemporary = false;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    /** The real identity has been entered; the patient is an ordinary one from now on. */
    public void completeIdentity() {
        this.isTemporary = false;
    }

    @PrePersist
    @PreUpdate
    void updateSearchColumns() {
        this.fullNameSearch = VietnameseText.toSearchForm(fullName);
    }
}
