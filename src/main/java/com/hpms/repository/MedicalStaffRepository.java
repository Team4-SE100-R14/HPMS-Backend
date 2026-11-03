package com.hpms.repository;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicalStaffRepository extends JpaRepository<MedicalStaff, String> {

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

    /** Staff code of the person who owns the login account; empty for accounts without a staff profile. */
    @Query("select s.staffId from MedicalStaff s where s.account.userId = :userId")
    Optional<String> findStaffIdByAccountId(@Param("userId") String userId);
}
