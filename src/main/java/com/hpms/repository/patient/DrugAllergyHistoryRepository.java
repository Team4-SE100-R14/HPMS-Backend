package com.hpms.repository.patient;

import com.hpms.entity.patient.DrugAllergyHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DrugAllergyHistoryRepository extends JpaRepository<DrugAllergyHistory, String> {

    /** An allergy that still applies, only when it belongs to this patient. */
    Optional<DrugAllergyHistory> findByAllergyIdAndPatient_PatientIdAndIsActiveTrue(String allergyId,
                                                                                  String patientId);

    /** The allergies of a patient that still apply, the most recently recorded first. */
    @Query("select new com.hpms.repository.patient.DrugAllergyRow("
            + "a.allergyId, a.activeIngredient, a.severity, a.clinicalManifestation, a.recordedDate) "
            + "from DrugAllergyHistory a "
            + "where a.patient.patientId = :patientId and a.isActive = true "
            + "order by a.recordedDate desc, a.allergyId")
    List<DrugAllergyRow> findActiveByPatientId(@Param("patientId") String patientId);
}
