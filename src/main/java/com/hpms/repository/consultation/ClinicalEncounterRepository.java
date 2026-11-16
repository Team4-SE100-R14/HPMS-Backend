package com.hpms.repository.consultation;

import com.hpms.entity.consultation.ClinicalEncounter;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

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
     * Visits that are not finished and were received before the cutoff, oldest first, locked for update. A row that
     * another transaction holds is skipped, not waited for, so several application nodes can run the automatic lock
     * at the same time without handling the same visit twice.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("select e from ClinicalEncounter e where e.status <> :finished and e.examDateTime < :cutoff "
            + "order by e.examDateTime")
    List<ClinicalEncounter> findExpiredForLock(@Param("finished") String finished, @Param("cutoff") Instant cutoff,
                                               Pageable pageable);

    /**
     * The visits of the given departments with the given status, in calling order: the lowest priority number first,
     * then the earlier reception day, then the order of arrival within the day. A visit that waited past midnight
     * therefore stays in the queue, ahead of today's visits of the same priority, until it is called or locked
     * automatically after 24 hours.
     */
    @Query(value = "select new com.hpms.repository.consultation.EncounterQueueRow("
            + "e.encounterId, p.patientId, p.fullName, p.dateOfBirth, p.gender, e.chiefComplaint, "
            + "e.acuityCategory, e.priorityLevel, e.queueNumber, d.departmentCode, d.departmentName, "
            + "e.status, e.createdAt, e.queueDate) "
            + "from ClinicalEncounter e join e.patient p join e.department d "
            + "where d.departmentCode in :departments and e.status = :status "
            + "order by e.priorityLevel, e.queueDate, e.queueNumber",
            countQuery = "select count(e) from ClinicalEncounter e join e.department d "
                    + "where d.departmentCode in :departments and e.status = :status")
    Page<EncounterQueueRow> findQueue(@Param("departments") Collection<String> departments,
                                      @Param("status") String status,
                                      Pageable pageable);
}
