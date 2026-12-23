package com.hpms.service.department;

import com.hpms.dto.request.department.CreateDepartmentRequest;
import com.hpms.dto.request.department.UpdateDepartmentRequest;
import com.hpms.dto.response.department.DepartmentResponse;

import java.util.List;

/**
 * Hospital department catalog and admin configuration service.
 */
public interface DepartmentService {

    record Filter(Boolean activeOnly, Boolean hasBeds, String departmentType, String query) {
    }

    List<DepartmentResponse> listDepartments(Filter filter);

    DepartmentResponse getDepartment(String departmentCode);

    DepartmentResponse createDepartment(CreateDepartmentRequest request, String actorId);

    DepartmentResponse updateDepartment(String departmentCode, UpdateDepartmentRequest request, String actorId);

    void deleteDepartment(String departmentCode, String actorId);
}
