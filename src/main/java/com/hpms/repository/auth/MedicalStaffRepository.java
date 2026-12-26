package com.hpms.repository.auth;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicalStaffRepository
        extends JpaRepository<MedicalStaff, String>, JpaSpecificationExecutor<MedicalStaff> {

    /**
     * Login account linked to a staff code; empty when the code is unknown or has
     * no account.
     */
    @Query("select s.account from MedicalStaff s where s.staffId = :staffId")
    Optional<UserAccount> findAccountByStaffId(@Param("staffId") String staffId);

    /**
     * Department codes (from {@code staff_department}) assigned to the staff member
     * who owns the account.
     */
    @Query("select sd.department.departmentCode from StaffDepartment sd "
            + "where sd.staff.account.userId = :userId order by sd.department.departmentCode")
    List<String> findDepartmentCodesByAccountId(@Param("userId") String userId);

    /** The departments of the staff member who owns the account, with their names, by department code. */
    @Query("select new com.hpms.repository.auth.StaffDepartmentRow(sd.department.departmentCode, "
            + "sd.department.departmentName) from StaffDepartment sd "
            + "where sd.staff.account.userId = :userId order by sd.department.departmentCode")
    List<StaffDepartmentRow> findDepartmentsByAccountId(@Param("userId") String userId);

    /** Full name of the staff member who owns the account; empty when the account belongs to no staff member. */
    @Query("select s.fullName from MedicalStaff s where s.account.userId = :userId")
    Optional<String> findFullNameByAccountId(@Param("userId") String userId);

    /** Whether some staff member's phone number has this blind index (see {@code PiiBlindIndex}). */
    boolean existsByPhoneNumberHash(String phoneNumberHash);

    boolean existsByCitizenIdHash(String citizenIdHash);

    Optional<MedicalStaff> findByPhoneNumberHash(String phoneNumberHash);

    Optional<MedicalStaff> findByCitizenIdHash(String citizenIdHash);

    /** Filtered, paged search; the account is fetched with the page so listing does not query per row. */
    @Override
    @EntityGraph(attributePaths = "account")
    Page<MedicalStaff> findAll(Specification<MedicalStaff> spec, Pageable pageable);

    /** Role of the staff profile that belongs to the login account; empty for accounts without a staff profile. */
    @Query("select s.role from MedicalStaff s where s.account.userId = :userId")
    Optional<String> findRoleByAccountId(@Param("userId") String userId);

    /** Staff code of the person who owns the login account; empty for accounts without a staff profile. */
    /**
     * Whether the staff member is a doctor with an active account who works in the department: either it is the
     * department on the staff profile or one of the departments listed for the staff member.
     */
    @Query("select count(s) > 0 from MedicalStaff s left join s.department profileDepartment "
            + "where s.staffId = :staffId and s.role = 'DOCTOR' and s.account.isActive = true "
            + "and (profileDepartment.departmentCode = :departmentCode "
            + "or exists (select 1 from StaffDepartment listed where listed.staff = s "
            + "and listed.department.departmentCode = :departmentCode))")
    boolean isActiveDoctorOfDepartment(@Param("staffId") String staffId,
                                       @Param("departmentCode") String departmentCode);

    /**
     * The doctors with an active account who work in the department, by the same rule as
     * {@link #isActiveDoctorOfDepartment}, ordered by name.
     */
    @Query("select s from MedicalStaff s left join s.department profileDepartment "
            + "where s.role = 'DOCTOR' and s.account.isActive = true "
            + "and (profileDepartment.departmentCode = :departmentCode "
            + "or exists (select 1 from StaffDepartment listed where listed.staff = s "
            + "and listed.department.departmentCode = :departmentCode)) "
            + "order by s.fullName, s.staffId")
    List<MedicalStaff> findActiveDoctorsOfDepartment(@Param("departmentCode") String departmentCode);

    @Query("select s.staffId from MedicalStaff s where s.account.userId = :userId")
    Optional<String> findStaffIdByAccountId(@Param("userId") String userId);

    /** Full staff profile linked to the login account; empty for accounts without a staff profile. */
    Optional<MedicalStaff> findByAccount_UserId(String userId);

    /**
     * Loads the staff member and locks the row until the transaction ends, so that the calls of one doctor run one
     * after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from MedicalStaff s where s.staffId = :staffId")
    Optional<MedicalStaff> findByIdForUpdate(@Param("staffId") String staffId);
}
