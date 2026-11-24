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
}
