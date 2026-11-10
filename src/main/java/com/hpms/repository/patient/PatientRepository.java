package com.hpms.repository.patient;

import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PatientRepository extends JpaRepository<Patient, String> {

    /** Login account linked to a patient code; empty when the code is unknown or has no account. */
    @Query("select p.user from Patient p where p.patientId = :patientId")
    Optional<UserAccount> findAccountByPatientId(@Param("patientId") String patientId);
}
