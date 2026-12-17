package com.hpms.controller.inpatient;

import com.hpms.constant.InpatientConstants;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.InpatientDepartmentResponse;
import com.hpms.service.inpatient.InpatientDepartmentService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The choices of the admission form: the departments that take inpatients and the doctors of one of them. Nurses and
 * doctors only; the answers hold no patient data.
 */
@RestController
@RequestMapping("/api/v1/inpatient-departments")
@PreAuthorize(InpatientConstants.DEPARTMENT_READERS)
public class InpatientDepartmentController {

    private final InpatientDepartmentService departmentService;

    public InpatientDepartmentController(InpatientDepartmentService departmentService) {
        this.departmentService = departmentService;
    }

    /** The active departments that take inpatients. */
    @GetMapping
    public BaseResponse<List<InpatientDepartmentResponse>> listInpatientDepartments() {
        return BaseResponse.ok("Danh sách khoa điều trị nội trú", departmentService.listInpatientDepartments());
    }

    /** The doctors who can be in charge of a patient admitted to this department. */
    @GetMapping("/{departmentCode}/doctors")
    public BaseResponse<List<DoctorSummary>> listDoctorsOfDepartment(@PathVariable String departmentCode) {
        return BaseResponse.ok("Danh sách bác sĩ của khoa", departmentService.listDoctorsOfDepartment(departmentCode));
    }
}
