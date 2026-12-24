package com.hpms.service.inpatient.impl;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.InpatientDepartmentResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.mapper.InpatientMapper;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.service.inpatient.InpatientDepartmentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class InpatientDepartmentServiceImpl implements InpatientDepartmentService {

    private final DepartmentRepository departmentRepository;
    private final MedicalStaffRepository medicalStaffRepository;

    public InpatientDepartmentServiceImpl(DepartmentRepository departmentRepository,
                                          MedicalStaffRepository medicalStaffRepository) {
        this.departmentRepository = departmentRepository;
        this.medicalStaffRepository = medicalStaffRepository;
    }

    /** Master data without patient information, so a plain read that is not traced. */
    @Override
    @Transactional(readOnly = true)
    public List<InpatientDepartmentResponse> listInpatientDepartments() {
        return departmentRepository
                .findByHasBedsTrueAndIsActiveTrueOrderByDepartmentName()
                .stream()
                .map(InpatientMapper::toDepartmentResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DoctorSummary> listDoctorsOfDepartment(String departmentCode) {
        requireInpatientDepartment(departmentCode);
        return medicalStaffRepository.findActiveDoctorsOfDepartment(departmentCode).stream()
                .map(InpatientMapper::toDoctorSummary)
                .toList();
    }

    /** The department must be active and configured to own beds, as an admission requires. */
    private void requireInpatientDepartment(String departmentCode) {
        boolean takesInpatients = departmentRepository.findById(departmentCode)
                .filter(department -> Boolean.TRUE.equals(department.getIsActive()))
                .filter(department -> Boolean.TRUE.equals(department.getHasBeds()))
                .isPresent();
        if (!takesInpatients) {
            throw new AppException(InpatientErrorCode.TREATMENT_DEPARTMENT_INVALID);
        }
    }
}
