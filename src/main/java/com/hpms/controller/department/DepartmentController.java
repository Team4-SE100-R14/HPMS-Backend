package com.hpms.controller.department;

import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.department.DepartmentResponse;
import com.hpms.service.department.DepartmentService;
import com.hpms.util.TextUtil;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Shared read-only catalog of hospital departments for authenticated staff screens (replacing hardcoded lists).
 */
@RestController
@RequestMapping("/api/v1/departments")
@PreAuthorize("hasAnyRole('ADMIN', 'DOCTOR', 'NURSE', 'RECEPTIONIST', 'TECHNICIAN')")
public class DepartmentController {

    private final DepartmentService departmentService;

    public DepartmentController(DepartmentService departmentService) {
        this.departmentService = departmentService;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<List<DepartmentResponse>>> list(
            @RequestParam(defaultValue = "true") boolean activeOnly,
            @RequestParam(required = false) Boolean hasBeds,
            @RequestParam(required = false) String type,
            @RequestParam(name = "q", required = false) String query) {
        List<DepartmentResponse> departments = departmentService.listDepartments(
                new DepartmentService.Filter(activeOnly, hasBeds, TextUtil.blankToNull(type), TextUtil.blankToNull(query)));
        return ResponseEntity.ok(BaseResponse.ok("Danh sách khoa/phòng", departments));
    }
}
