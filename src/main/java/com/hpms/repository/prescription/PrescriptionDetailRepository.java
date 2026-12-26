package com.hpms.repository.prescription;

import com.hpms.entity.prescription.PrescriptionDetail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface PrescriptionDetailRepository extends JpaRepository<PrescriptionDetail, String> {

    /** The medicines of the given prescriptions, with their catalog entry, in the order they were prescribed. */
    @Query("select d from PrescriptionDetail d join fetch d.medication "
            + "where d.prescription.prescriptionId in :prescriptionIds order by d.detailId")
    List<PrescriptionDetail> findByPrescriptionIds(@Param("prescriptionIds") Collection<String> prescriptionIds);

    /**
     * Every line of the patient's prescriptions that stand: issued (in the given status), not replaced by a later
     * prescription in that status, and from visits in the given status. With the medicine, the prescription and its
     * doctor; the most recently prescribed first.
     */
    @Query("select d from PrescriptionDetail d join fetch d.medication join fetch d.prescription p "
            + "left join fetch p.doctor "
            + "where p.encounter.patient.patientId = :patientId and p.encounter.status = :encounterStatus "
            + "and p.status = :status "
            + "and not exists (select c.prescriptionId from Prescription c "
            + "where c.parentPrescription = p and c.status = :status) "
            + "order by p.prescribedDateTime desc, d.detailId")
    List<PrescriptionDetail> findStandingByPatient(@Param("patientId") String patientId,
                                                  @Param("encounterStatus") String encounterStatus,
                                                  @Param("status") String status);

    /**
     * Detail IDs of standing prescriptions whose course is active on {@code today} in the hospital's calendar
     * ({@code Asia/Ho_Chi_Minh}), filtered directly in PostgreSQL to avoid loading expired historical rows (PT-07).
     */
    @Query(value = """
            SELECT d.detail_id
            FROM prescription_detail d
            JOIN prescription p ON p.prescription_id = d.prescription_id
            JOIN clinical_encounter e ON e.encounter_id = p.encounter_id
            WHERE e.patient_id = :patientId
              AND e.status = :encounterStatus
              AND p.status = :status
              AND d.duration_days IS NOT NULL
              AND d.duration_days >= 1
              AND NOT EXISTS (
                  SELECT 1 FROM prescription c
                  WHERE c.parent_prescription_id = p.prescription_id
                    AND c.status = :status
              )
              AND (p.prescribed_date_time AT TIME ZONE 'Asia/Ho_Chi_Minh')::date <= :today
              AND ((p.prescribed_date_time AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + (d.duration_days - 1)) >= :today
            ORDER BY p.prescribed_date_time DESC, d.detail_id
            """, nativeQuery = true)
    List<String> findActiveStandingDetailIds(@Param("patientId") String patientId,
                                             @Param("encounterStatus") String encounterStatus,
                                             @Param("status") String status,
                                             @Param("today") java.time.LocalDate today);

    /** Fetches prescription details with medication, prescription, and doctor for a specific page of detail IDs. */
    @Query("select d from PrescriptionDetail d join fetch d.medication join fetch d.prescription p "
            + "left join fetch p.doctor where d.detailId in :detailIds order by p.prescribedDateTime desc, d.detailId")
    List<PrescriptionDetail> findDetailedByIds(@Param("detailIds") Collection<String> detailIds);
}
