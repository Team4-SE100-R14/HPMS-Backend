package com.hpms.repository.auth;

import com.hpms.entity.auth.Department;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface DepartmentRepository extends JpaRepository<Department, String> {

    /** All departments ordered by name, then code for deterministic output. */
    List<Department> findAllByOrderByDepartmentNameAscDepartmentCodeAsc();

    /** Active departments configured to own beds, ordered by name. */
    List<Department> findByHasBedsTrueAndIsActiveTrueOrderByDepartmentName();

    /** Those of the given departments that are configured to own beds, ordered by name. */
    List<Department> findByDepartmentCodeInAndHasBedsTrueOrderByDepartmentName(Collection<String> departmentCodes);

    /** The active departments of this type, ordered by name. */
    List<Department> findByDepartmentTypeAndIsActiveTrueOrderByDepartmentName(String departmentType);

    /** Those of the given departments that are of this type, ordered by name. */
    List<Department> findByDepartmentCodeInAndDepartmentTypeOrderByDepartmentName(Collection<String> departmentCodes,
                                                                                  String departmentType);

    /** Distinct medical staff linked directly or via staff_department to this department. */
    @Query(value = "SELECT COUNT(DISTINCT staff_id) FROM ("
            + "SELECT staff_id FROM medical_staff WHERE department_code = :code "
            + "UNION "
            + "SELECT staff_id FROM staff_department WHERE department_code = :code"
            + ") s", nativeQuery = true)
    long countLinkedStaff(@Param("code") String departmentCode);

    /** Total beds belonging to this department. */
    @Query(value = "SELECT COUNT(*) FROM bed WHERE department_code = :code", nativeQuery = true)
    long countBeds(@Param("code") String departmentCode);

    /** Currently occupied beds in this department. */
    @Query(value = "SELECT COUNT(*) FROM bed WHERE department_code = :code AND bed_status = 'OCCUPIED'",
            nativeQuery = true)
    long countOccupiedBeds(@Param("code") String departmentCode);

    /** Total inpatient records admitted to this department. */
    @Query(value = "SELECT COUNT(*) FROM inpatient_record WHERE admitting_department_code = :code",
            nativeQuery = true)
    long countInpatientRecords(@Param("code") String departmentCode);

    /** Open inpatient records (INITIALIZED or UNDER_TREATMENT) in this department. */
    @Query(value = "SELECT COUNT(*) FROM inpatient_record "
            + "WHERE admitting_department_code = :code AND status IN ('INITIALIZED', 'UNDER_TREATMENT')",
            nativeQuery = true)
    long countOpenInpatientRecords(@Param("code") String departmentCode);

    /** Total clinical encounters assigned to this department. */
    @Query(value = "SELECT COUNT(*) FROM clinical_encounter WHERE department_code = :code", nativeQuery = true)
    long countEncounters(@Param("code") String departmentCode);

    /** Open clinical encounters (waiting, in progress, or awaiting lab) in this department. */
    @Query(value = "SELECT COUNT(*) FROM clinical_encounter "
            + "WHERE department_code = :code AND status IN ('WAITING', 'IN_PROGRESS', 'AWAITING_LAB')",
            nativeQuery = true)
    long countOpenEncounters(@Param("code") String departmentCode);

    /** Queue counter rows referencing this department. */
    @Query(value = "SELECT COUNT(*) FROM queue_counter WHERE department_code = :code", nativeQuery = true)
    long countQueueCounters(@Param("code") String departmentCode);

    /** Medical alerts referencing this department. */
    @Query(value = "SELECT COUNT(*) FROM medical_alert WHERE department_code = :code", nativeQuery = true)
    long countMedicalAlerts(@Param("code") String departmentCode);
}
