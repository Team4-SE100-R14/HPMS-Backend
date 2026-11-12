package com.hpms.repository.auth;

import com.hpms.entity.auth.StaffDepartment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface StaffDepartmentRepository extends JpaRepository<StaffDepartment, String> {

    List<StaffDepartment> findByStaff_StaffIdIn(Collection<String> staffIds);

    void deleteByStaff_StaffId(String staffId);
}
