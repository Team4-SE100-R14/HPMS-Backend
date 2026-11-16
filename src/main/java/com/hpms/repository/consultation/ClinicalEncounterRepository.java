package com.hpms.repository.consultation;

import com.hpms.entity.consultation.ClinicalEncounter;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;

public interface ClinicalEncounterRepository extends JpaRepository<ClinicalEncounter, String> {

    /** Whether the doctor is the examining doctor of an encounter of this patient that is not yet locked. */
    @Query("select count(e) > 0 from ClinicalEncounter e "
            + "where e.patient.patientId = :patientId and e.doctor.staffId = :staffId and e.isLocked = false")
    boolean existsOpenEncounter(@Param("patientId") String patientId, @Param("staffId") String staffId);

    /**
     * Whether the patient already has a visit in one of the given statuses. The reception passes the open statuses:
     * a patient waits in one queue at a time. (The database enforces the same rule with a unique index, which decides
     * when two receptionists register the same patient at once.)
     */
    boolean existsByPatient_PatientIdAndStatusIn(String patientId, Collection<String> statuses);

    /**
     * The visits of the given departments with the given status, in calling order: a Code Red visit first, then the
     * lowest priority number, then the earlier reception day, then the order of arrival within the day. A visit that waited past midnight
     * therefore stays in the queue, ahead of today's visits of the same priority, until it is called.
     */
    @Query(value = "select new com.hpms.repository.consultation.EncounterQueueRow("
            + "e.encounterId, p.patientId, p.fullName, p.dateOfBirth, p.gender, e.chiefComplaint, "
            + "e.acuityCategory, e.priorityLevel, e.queueNumber, d.departmentCode, d.departmentName, "
            + "e.status, e.createdAt, e.queueDate, p.isTemporary, e.isCodeRed) "
            + "from ClinicalEncounter e join e.patient p join e.department d "
            + "where d.departmentCode in :departments and e.status = :status "
            + "order by e.isCodeRed desc, e.priorityLevel, e.queueDate, e.queueNumber",
            countQuery = "select count(e) from ClinicalEncounter e join e.department d "
                    + "where d.departmentCode in :departments and e.status = :status")
    Page<EncounterQueueRow> findQueue(@Param("departments") Collection<String> departments,
                                      @Param("status") String status,
                                      Pageable pageable);

    /**
     * The Code Red visits whose patient has not been identified yet, the oldest first, so that the list works as a
     * to-do list for the front desk.
     */
    @Query(value = "select new com.hpms.repository.consultation.UnidentifiedCodeRedRow("
            + "e.encounterId, p.patientId, p.fullName, e.queueNumber, e.queueDate, e.status, e.chiefComplaint, "
            + "e.createdAt) "
            + "from ClinicalEncounter e join e.patient p "
            + "where e.isCodeRed = true and p.isTemporary = true order by e.createdAt, e.encounterId",
            countQuery = "select count(e) from ClinicalEncounter e join e.patient p "
                    + "where e.isCodeRed = true and p.isTemporary = true")
    Page<UnidentifiedCodeRedRow> findUnidentifiedCodeRed(Pageable pageable);

    /**
     * A Code Red visit, locked for update: two people entering the identity of the same patient at once are served
     * one after the other, and the second finds the identity already entered.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ClinicalEncounter e where e.encounterId = :encounterId and e.isCodeRed = true")
    Optional<ClinicalEncounter> findCodeRedForUpdate(@Param("encounterId") String encounterId);
}
