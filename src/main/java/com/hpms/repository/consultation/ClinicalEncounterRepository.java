package com.hpms.repository.consultation;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import org.hibernate.jpa.SpecHints;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ClinicalEncounterRepository extends JpaRepository<ClinicalEncounter, String> {

    /** Hibernate's lock timeout that stands for {@code SKIP LOCKED}. */
    String SKIP_LOCKED = "-2";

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
     * The visits of the given departments with the given status, in calling order: the lowest priority number first,
     * then the earlier reception day, then the order of arrival within the day. A visit that waited past midnight
     * therefore stays in the queue, ahead of today's visits of the same priority, until it is called.
     */
    @Query(value = "select new com.hpms.repository.consultation.EncounterQueueRow("
            + "e.encounterId, p.patientId, p.fullName, p.dateOfBirth, p.gender, e.chiefComplaint, "
            + "e.acuityCategory, e.priorityLevel, e.queueNumber, d.departmentCode, d.departmentName, "
            + "e.status, e.createdAt, e.queueDate) "
            + "from ClinicalEncounter e join e.patient p join e.department d "
            + "where d.departmentCode in :departmentCodes and e.status = :status "
            + "order by e.priorityLevel, e.queueDate, e.queueNumber",
            countQuery = "select count(e) from ClinicalEncounter e join e.department d "
                    + "where d.departmentCode in :departmentCodes and e.status = :status")
    Page<EncounterQueueRow> findQueueRows(@Param("departmentCodes") Collection<String> departmentCodes,
                                      @Param("status") String status,
                                      Pageable pageable);

    /**
     * The visits a doctor has open: the ones in progress first, then the ones awaiting results, each group by the time
     * the doctor called the patient in. One query that reads the patient with them. Visits of other doctors, waiting
     * visits and completed visits are not read.
     */
    @Query("select new com.hpms.repository.consultation.MyEncounterRow("
            + "e.encounterId, e.status, p.patientId, p.fullName, p.dateOfBirth, p.gender, e.chiefComplaint, "
            + "e.queueNumber, d.departmentCode, e.startedAt) "
            + "from ClinicalEncounter e join e.patient p left join e.department d "
            + "where e.doctor.staffId = :staffId and e.status in :statuses and e.isLocked = false "
            + "order by case when e.status = 'IN_PROGRESS' then 0 else 1 end, e.startedAt, e.encounterId")
    List<MyEncounterRow> findOpenOfDoctor(@Param("staffId") String staffId,
                                          @Param("statuses") Collection<String> statuses);

    /**
     * Loads the encounter and locks its row until the transaction ends, so two sign-offs of the same encounter
     * run one after the other and the second sees it already completed.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ClinicalEncounter e where e.encounterId = :encounterId")
    Optional<ClinicalEncounter> findByIdForUpdate(@Param("encounterId") String encounterId);

    /**
     * The same lock, without waiting: the answer is empty when another transaction holds the row, so the job that
     * closes old visits never stands in the way of a doctor.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = SpecHints.HINT_SPEC_LOCK_TIMEOUT, value = SKIP_LOCKED))
    @Query("select e from ClinicalEncounter e where e.encounterId = :encounterId")
    Optional<ClinicalEncounter> findByIdForUpdateSkipLocked(@Param("encounterId") String encounterId);

    /**
     * The codes of the visits in one of the given statuses whose patient was received at or before
     * {@code receivedUntil}, in the order of the codes, starting after {@code afterEncounterId}.
     */
    @Query("select e.encounterId from ClinicalEncounter e where e.status in :statuses "
            + "and e.examDateTime <= :receivedUntil and e.encounterId > :afterEncounterId order by e.encounterId")
    List<String> findOverdueEncounterIds(@Param("statuses") Collection<String> statuses,
                                         @Param("receivedUntil") Instant receivedUntil,
                                         @Param("afterEncounterId") String afterEncounterId, Limit limit);

    /**
     * Whether the doctor is treating this patient right now: has an encounter of the patient that is not locked
     * and in one of {@code activeStatuses} (a patient who is only waiting does not count).
     */
    @Query("select count(e) > 0 from ClinicalEncounter e "
            + "where e.patient.patientId = :patientId and e.doctor.staffId = :staffId "
            + "and e.isLocked = false and e.status in :activeStatuses")
    boolean existsActiveEncounter(@Param("patientId") String patientId, @Param("staffId") String staffId,
                                  @Param("activeStatuses") Collection<String> activeStatuses);

    /** Whether the doctor has ever had an encounter with the patient, whatever its status. */
    boolean existsByPatient_PatientIdAndDoctor_StaffId(String patientId, String staffId);

    /**
     * Whether the doctor is examining a patient right now: a visit of that doctor in the given status. A doctor
     * examines one patient at a time.
     */
    boolean existsByDoctor_StaffIdAndStatus(String staffId, String status);

    /**
     * Calls the patient in: the visit goes to {@code newStatus} with this doctor and the start time, but only where it
     * is still in {@code expectedStatus}. Two doctors calling the same patient at once both run this, and the
     * database lets only one of them change the row, so the answer {@code 1} means "this call got the patient" and
     * {@code 0} means someone else did. What the persistence context holds is flushed before and cleared after, so a
     * visit read before the call is not used any more.
     *
     * @return the number of visits changed: 1, or 0 when the visit was no longer in the expected status
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ClinicalEncounter e set e.status = :newStatus, e.doctor = :doctor, e.startedAt = :startedAt "
            + "where e.encounterId = :encounterId and e.status = :expectedStatus")
    int startExamination(@Param("encounterId") String encounterId, @Param("doctor") MedicalStaff doctor,
                         @Param("startedAt") Instant startedAt, @Param("expectedStatus") String expectedStatus,
                         @Param("newStatus") String newStatus);

    /**
     * The chronic diseases the patient has been diagnosed with: the final diagnoses of the patient's visits in the
     * given status whose catalog entry is flagged chronic, one line per disease with the first and the latest time
     * it was diagnosed, the most recent first.
     */
    @Query("select new com.hpms.repository.consultation.ChronicConditionRow(i.icd10Code, i.diseaseNameVi, "
            + "min(e.completionTime), max(e.completionTime)) "
            + "from ClinicalEncounter e join e.finalDiagnosis i "
            + "where e.patient.patientId = :patientId and e.status = :status and i.isChronicDisease = true "
            + "group by i.icd10Code, i.diseaseNameVi "
            + "order by max(e.completionTime) desc, i.icd10Code")
    List<ChronicConditionRow> findChronicConditions(@Param("patientId") String patientId,
                                                    @Param("status") String status);

    /** The patient's visits in the given status, the most recent first, with the doctor and the final diagnosis. */
    @Query(value = "select new com.hpms.repository.consultation.PatientEncounterRow("
            + "e.encounterId, e.examDateTime, doc.fullName, dep.departmentName, i.icd10Code, i.diseaseNameVi, "
            + "e.closureNote) from ClinicalEncounter e left join e.doctor doc left join doc.department dep "
            + "left join e.finalDiagnosis i "
            + "where e.patient.patientId = :patientId and e.status = :status "
            + "order by e.examDateTime desc, e.encounterId",
            countQuery = "select count(e) from ClinicalEncounter e "
                    + "where e.patient.patientId = :patientId and e.status = :status")
    Page<PatientEncounterRow> findPatientEncounters(@Param("patientId") String patientId,
                                                    @Param("status") String status, Pageable pageable);

    /** One visit with what the portal shows of it: the doctor, the doctor's department and the final diagnosis. */
    @Query("select e from ClinicalEncounter e left join fetch e.doctor doc left join fetch doc.department "
            + "left join fetch e.finalDiagnosis where e.encounterId = :encounterId")
    Optional<ClinicalEncounter> findWithDoctorAndDiagnosisById(@Param("encounterId") String encounterId);
}
