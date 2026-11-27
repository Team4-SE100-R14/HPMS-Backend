package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.InpatientRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InpatientRecordRepository extends JpaRepository<InpatientRecord, String> {

    /** Whether the doctor is the attending doctor of an admission of this patient in the given status. */
    @Query("select count(r) > 0 from InpatientRecord r "
            + "where r.healthRecord.patient.patientId = :patientId "
            + "and r.attendingDoctor.staffId = :staffId and r.status = :status")
    boolean existsByAttendingDoctorAndStatus(@Param("patientId") String patientId,
                                             @Param("staffId") String staffId,
                                             @Param("status") String status);

    /**
     * The patient's admissions in the given status, the most recently admitted first, with the department and the
     * ICD-10 diagnosis on the record (both may be missing).
     */
    @Query(value = "select new com.hpms.repository.inpatient.InpatientSummaryRow("
            + "r.inpatientId, dep.departmentName, r.admissionDateTime, r.dischargeDateTime, r.admissionDiagnosis, "
            + "i.icd10Code, i.diseaseNameVi, r.dischargeConclusion) "
            + "from InpatientRecord r left join r.admittingDepartment dep left join r.icd10Diagnosis i "
            + "where r.healthRecord.patient.patientId = :patientId and r.status = :status "
            + "order by r.admissionDateTime desc, r.inpatientId",
            countQuery = "select count(r) from InpatientRecord r "
                    + "where r.healthRecord.patient.patientId = :patientId and r.status = :status")
    Page<InpatientSummaryRow> findPatientAdmissions(@Param("patientId") String patientId,
                                                    @Param("status") String status, Pageable pageable);
}
