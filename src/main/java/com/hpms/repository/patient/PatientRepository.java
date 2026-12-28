package com.hpms.repository.patient;

import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PatientRepository extends JpaRepository<Patient, String>, JpaSpecificationExecutor<Patient> {

    /** The patient a login account belongs to; empty when the account is not linked to a patient. */
    Optional<Patient> findByUser_UserId(String userId);

    /** Login account linked to a patient code; empty when the code is unknown or has no account. */
    @Query("select p.user from Patient p where p.patientId = :patientId")
    Optional<UserAccount> findAccountByPatientId(@Param("patientId") String patientId);

    boolean existsByCitizenIdHash(String citizenIdHash);

    boolean existsByHealthInsuranceNumberHash(String healthInsuranceNumberHash);

    boolean existsByPhoneNumberHash(String phoneNumberHash);

    String SEARCH_SELECT = "select new com.hpms.repository.patient.PatientSearchRow("
            + "p.patientId, h.recordId, p.fullName, p.dateOfBirth, p.gender, "
            + "p.citizenId, p.phoneNumber, p.registrationDate) "
            + "from Patient p left join HealthRecord h on h.patient = p ";

    /** Lookup by the blind index of the citizen ID (see {@code PiiBlindIndex}). */
    @Query(SEARCH_SELECT + "where p.citizenIdHash = :hash order by p.patientId")
    List<PatientSearchRow> searchByCitizenIdHash(@Param("hash") String hash, Pageable limit);

    /** Lookup by the blind index of the phone number; a number may be shared, so several rows are possible. */
    @Query(SEARCH_SELECT + "where p.phoneNumberHash = :hash order by p.fullName, p.patientId")
    List<PatientSearchRow> searchByPhoneNumberHash(@Param("hash") String hash, Pageable limit);

    /**
     * Lookup by a name fragment alone, ignoring case and tone marks. {@code namePattern} is a {@code LIKE} pattern
     * over {@code VietnameseText.toSearchForm}, whose wildcards typed by the user were escaped with {@code !}.
     */
    @Query(SEARCH_SELECT + "where p.fullNameSearch like :namePattern escape '!' order by p.fullName, p.patientId")
    List<PatientSearchRow> searchByName(@Param("namePattern") String namePattern, Pageable limit);

    /**
     * Lookup by exact date of birth and a name fragment, ignoring case and tone marks. {@code namePattern} is a
     * {@code LIKE} pattern over {@code VietnameseText.toSearchForm}, whose wildcards typed by the user were
     * escaped with {@code !}.
     */
    @Query(SEARCH_SELECT + "where p.dateOfBirth = :dateOfBirth "
            + "and p.fullNameSearch like :namePattern escape '!' order by p.fullName, p.patientId")
    List<PatientSearchRow> searchByNameAndBirthDate(@Param("namePattern") String namePattern,
                                                    @Param("dateOfBirth") LocalDate dateOfBirth,
                                                    Pageable limit);

    /** Display data of one patient for the detail view; empty when the code is unknown. */
    @Query("select new com.hpms.repository.patient.PatientDetailRow("
            + "p.patientId, h.recordId, p.fullName, p.dateOfBirth, p.gender, p.citizenId, "
            + "p.phoneNumber, p.emergencyContactName, p.emergencyContactPhone, p.registrationDate) "
            + "from Patient p left join HealthRecord h on h.patient = p where p.patientId = :patientId")
    Optional<PatientDetailRow> findDetailByPatientId(@Param("patientId") String patientId);
}
