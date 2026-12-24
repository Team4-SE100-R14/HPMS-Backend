package com.hpms.repository.inpatient;

import com.hpms.entity.inpatient.Bed;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BedRepository extends JpaRepository<Bed, String> {

    /** All beds of one department with department eagerly loaded, ordered by room and bed code. */
    @Query("select b from Bed b join fetch b.department d where d.departmentCode = :departmentCode "
            + "order by b.roomNumber asc, b.bedId asc")
    List<Bed> findByDepartmentCodeWithDepartment(@Param("departmentCode") String departmentCode);

    /** All beds across the hospital with department eagerly loaded, ordered by department, room, and bed code. */
    @Query("select b from Bed b join fetch b.department d "
            + "order by d.departmentCode asc, b.roomNumber asc, b.bedId asc")
    List<Bed> findAllWithDepartment();

    /**
     * The beds of the departments, each with the patient under treatment in it (if any), the doctor in charge and the
     * start of the stay, in one query; ordered by room and bed.
     */
    @Query("select new com.hpms.repository.inpatient.BedRow("
            + "b.bedId, b.roomNumber, d.departmentCode, d.departmentName, b.bedStatus, "
            + "r.inpatientId, p.patientId, p.fullName, s.staffId, s.fullName, r.admissionDiagnosis, "
            + "r.admissionDateTime, u.startTime) "
            + "from Bed b join b.department d "
            + "left join InpatientRecord r on r.currentBed = b and r.status = :occupantStatus "
            + "left join r.healthRecord h left join h.patient p left join r.attendingDoctor s "
            + "left join BedUsageHistory u on u.inpatientRecord = r and u.bed = b and u.endTime is null "
            + "where d.departmentCode in :departmentCodes "
            + "order by b.roomNumber, b.bedId")
    List<BedRow> findBedRows(@Param("departmentCodes") Collection<String> departmentCodes,
                             @Param("occupantStatus") String occupantStatus);

    /**
     * Loads the bed and takes its row {@code FOR UPDATE} until the transaction ends: two nurses who give the same bed
     * to two patients are served one after the other, and the second one finds it taken.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bed b where b.bedId = :bedId")
    Optional<Bed> findByIdForUpdate(@Param("bedId") String bedId);

    /** The rooms that have a bed in the departments, each room once. */
    @Query("select distinct new com.hpms.repository.inpatient.BedRoomRow(d.departmentCode, b.roomNumber) "
            + "from Bed b join b.department d where d.departmentCode in :departmentCodes")
    List<BedRoomRow> findRooms(@Param("departmentCodes") Collection<String> departmentCodes);

    /** The same row for one bed; empty when the bed does not exist. */
    @Query("select new com.hpms.repository.inpatient.BedRow("
            + "b.bedId, b.roomNumber, d.departmentCode, d.departmentName, b.bedStatus, "
            + "r.inpatientId, p.patientId, p.fullName, s.staffId, s.fullName, r.admissionDiagnosis, "
            + "r.admissionDateTime, u.startTime) "
            + "from Bed b join b.department d "
            + "left join InpatientRecord r on r.currentBed = b and r.status = :occupantStatus "
            + "left join r.healthRecord h left join h.patient p left join r.attendingDoctor s "
            + "left join BedUsageHistory u on u.inpatientRecord = r and u.bed = b and u.endTime is null "
            + "where b.bedId = :bedId")
    Optional<BedRow> findBedRow(@Param("bedId") String bedId, @Param("occupantStatus") String occupantStatus);

    /**
     * The classified parameters of the newest valid (not voided) sheet of each inpatient: one row per parameter. A
     * sheet that was not evaluated yet has no rows, so its patient shows no reading until the evaluation is done.
     */
    @Query("select new com.hpms.repository.inpatient.BedReadingRow("
            + "x.inpatientId, x.measuredAt, x.parameterName, x.measuredValue, x.thresholdLevel) "
            + "from VitalParameterResult x join x.vitalsRecord v "
            + "where x.inpatientId in :inpatientIds and v.voidedAt is null "
            + "and not exists (select 1 from VitalSignsRecord newer "
            + "where newer.inpatientRecord = v.inpatientRecord and newer.voidedAt is null "
            + "and (newer.recordedDateTime > v.recordedDateTime "
            + "or (newer.recordedDateTime = v.recordedDateTime and newer.createdAt > v.createdAt)))")
    List<BedReadingRow> findLatestReadings(@Param("inpatientIds") Collection<String> inpatientIds);
}
