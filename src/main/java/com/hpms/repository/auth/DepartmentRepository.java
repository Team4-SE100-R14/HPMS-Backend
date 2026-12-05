package com.hpms.repository.auth;

import com.hpms.entity.auth.Department;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DepartmentRepository extends JpaRepository<Department, String> {

    /** The active departments of this type, ordered by name. */
    List<Department> findByDepartmentTypeAndIsActiveTrueOrderByDepartmentName(String departmentType);
}
