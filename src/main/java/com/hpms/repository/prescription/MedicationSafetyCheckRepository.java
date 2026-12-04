package com.hpms.repository.prescription;

import com.hpms.entity.prescription.MedicationSafetyCheck;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Append-only repository for medication safety check audit snapshots (UC-PRES-04.5).
 */
public interface MedicationSafetyCheckRepository extends JpaRepository<MedicationSafetyCheck, String> {

    /**
     * Lists all safety check evaluations conducted on a prescription, most recent first.
     */
    @Query("select s from MedicationSafetyCheck s where s.prescription.prescriptionId = :prescriptionId "
            + "order by s.evaluationDateTime desc, s.checkId desc")
    List<MedicationSafetyCheck> findByPrescriptionIdOrderByEvaluationDesc(@Param("prescriptionId") String prescriptionId);

    /**
     * Retrieves the latest safety check snapshot of a prescription.
     */
    default Optional<MedicationSafetyCheck> findLatestByPrescriptionId(String prescriptionId) {
        List<MedicationSafetyCheck> results = findByPrescriptionIdOrderByEvaluationDesc(prescriptionId);
        return results.isEmpty() ? Optional.empty() : Optional.of(results.get(0));
    }
}
