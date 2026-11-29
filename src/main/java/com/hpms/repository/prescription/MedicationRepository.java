package com.hpms.repository.prescription;

import com.hpms.entity.prescription.Medication;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MedicationRepository extends JpaRepository<Medication, String> {

    /** The medications that may still be prescribed: the formulary a doctor searches. */
    List<Medication> findByIsActiveTrue();
}
