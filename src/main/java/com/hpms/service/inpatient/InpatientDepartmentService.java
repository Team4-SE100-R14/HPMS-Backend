package com.hpms.service.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.InpatientDepartmentResponse;
import com.hpms.exception.AppException;

import java.util.List;

/**
 * The choices of the admission form: the departments that take inpatients and the doctors who can be in charge of a
 * patient in one of them. Only inpatient departments are offered, the same ones an admission accepts.
 */
public interface InpatientDepartmentService {

    /**
     * Lists the active departments that take inpatients.
     *
     * @return the departments, ordered by name
     */
    List<InpatientDepartmentResponse> listInpatientDepartments();

    /**
     * Lists the doctors with an active account who work in an inpatient department.
     *
     * @param departmentCode the inpatient department
     * @return the doctors, ordered by name
     * @throws AppException {@code INP_002} when the department does not exist, is not active or is not an inpatient one
     */
    List<DoctorSummary> listDoctorsOfDepartment(String departmentCode);
}
