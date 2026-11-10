package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.InpatientRecord;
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
}
