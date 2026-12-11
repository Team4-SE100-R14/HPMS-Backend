package com.hpms.dto.response.inpatient;

/**
 * A department that takes inpatients, as a choice on the admission form.
 *
 * @param departmentCode the code to send as the treatment department of an admission
 * @param departmentName the name to show
 */
public record InpatientDepartmentResponse(String departmentCode, String departmentName) {
}
