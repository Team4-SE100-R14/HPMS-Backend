package com.hpms.repository.auth;

import com.hpms.entity.auth.Department;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DepartmentRepository extends JpaRepository<Department, String> {
}
