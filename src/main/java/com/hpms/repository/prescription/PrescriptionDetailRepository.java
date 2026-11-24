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
}
