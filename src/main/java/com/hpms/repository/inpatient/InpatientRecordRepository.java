package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.InpatientRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InpatientRecordRepository extends JpaRepository<InpatientRecord, String> {

    /** Whether the doctor is the attending doctor of an admission of this patient in the given status. */
    @Query("select count(r) > 0 from InpatientRecord r "
            + "where r.healthRecord.patient.patientId = :patientId "
            + "and r.attendingDoctor.staffId = :staffId and r.status = :status")
    boolean existsByAttendingDoctorAndStatus(@Param("patientId") String patientId,
                                             @Param("staffId") String staffId,
                                             @Param("status") String status);

    /**
     * The inpatient records in this status in the departments, with their patient, department and doctor in one
     * query, the ones admitted longest ago first.
     */
    @Query(value = "select new com.hpms.repository.inpatient.InpatientQueueRow("
            + "r.inpatientId, p.patientId, p.fullName, d.departmentCode, d.departmentName, r.admissionDiagnosis, "
            + "i.icd10Code, s.staffId, s.fullName, r.admissionDateTime) "
            + "from InpatientRecord r join r.healthRecord h join h.patient p join r.admittingDepartment d "
            + "join r.attendingDoctor s left join r.icd10Diagnosis i "
            + "where d.departmentCode in :departmentCodes and r.status = :status "
            + "order by r.admissionDateTime, r.inpatientId",
            countQuery = "select count(r) from InpatientRecord r join r.admittingDepartment d "
                    + "where d.departmentCode in :departmentCodes and r.status = :status")
    Page<InpatientQueueRow> findQueueRows(@Param("departmentCodes") Collection<String> departmentCodes,
                                          @Param("status") String status, Pageable pageable);

    /** The record admitted from this visit; a visit admits at most once. */
    Optional<InpatientRecord> findBySourceEncounterId(String sourceEncounterId);

    /** Whether the health record has an inpatient record in one of these statuses (the open ones). */
    @Query("select count(r) > 0 from InpatientRecord r "
            + "where r.healthRecord.recordId = :healthRecordId and r.status in :statuses")
    boolean existsByHealthRecordAndStatusIn(@Param("healthRecordId") String healthRecordId,
                                            @Param("statuses") Collection<String> statuses);

    /**
     * Loads the record and takes its row {@code FOR SHARE} until the transaction ends: charting vital signs and
     * a discharge (which updates the row) cannot interleave, so no sheet lands on a record being discharged.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select r from InpatientRecord r where r.inpatientId = :inpatientId")
    Optional<InpatientRecord> findByIdForShare(@Param("inpatientId") String inpatientId);

    /**
     * Loads the record and takes its row {@code FOR UPDATE}: the evaluations of one patient's sheets run one after
     * the other, so an older sheet cannot set a cooldown after a newer sheet's normal reading has cleared it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from InpatientRecord r where r.inpatientId = :inpatientId")
    Optional<InpatientRecord> findByIdForUpdate(@Param("inpatientId") String inpatientId);

    /**
     * Admitted patients of the wards, that is of the departments of their bed, or of the admitting department while
     * they have no bed: the worklist a nurse picks a patient from. Everything the list shows is fetched in this one
     * query (patient, bed, departments), so listing N patients is not N times four more queries.
     */
    @Query("select r from InpatientRecord r join fetch r.healthRecord h join fetch h.patient "
            + "left join fetch r.currentBed b left join fetch b.department bd "
            + "left join fetch r.admittingDepartment ad "
            + "where r.status = :status and coalesce(bd.departmentCode, ad.departmentCode) in :departmentCodes "
            + "order by b.roomNumber, b.bedId, r.inpatientId")
    List<InpatientRecord> findByStatusInDepartments(@Param("status") String status,
                                                    @Param("departmentCodes") Collection<String> departmentCodes);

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

    /** Whether the doctor is, or was, the attending doctor of any inpatient stay of the patient. */
    boolean existsByHealthRecord_Patient_PatientIdAndAttendingDoctor_StaffId(String patientId, String staffId);
}
