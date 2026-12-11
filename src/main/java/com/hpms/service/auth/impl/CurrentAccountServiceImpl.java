package com.hpms.service.auth.impl;

import com.hpms.dto.response.auth.CurrentAccountResponse;
import com.hpms.dto.response.auth.CurrentAccountResponse.DepartmentInfo;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.auth.CurrentAccountService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CurrentAccountServiceImpl implements CurrentAccountService {

    private final UserAccountRepository userRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final PatientRepository patientRepository;

    public CurrentAccountServiceImpl(UserAccountRepository userRepository,
                                     MedicalStaffRepository medicalStaffRepository,
                                     PatientRepository patientRepository) {
        this.userRepository = userRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.patientRepository = patientRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public CurrentAccountResponse describe(String userId) {
        UserAccount user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(SystemErrorCode.UNAUTHORIZED));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        boolean patient = Role.PATIENT.is(user.getRole());
        String fullName = patient
                ? patientRepository.findByUser_UserId(userId).map(Patient::getFullName).orElse(null)
                : medicalStaffRepository.findFullNameByAccountId(userId).orElse(null);
        List<DepartmentInfo> departments = patient ? List.of()
                : medicalStaffRepository.findDepartmentsByAccountId(userId).stream()
                        .map(row -> new DepartmentInfo(row.departmentCode(), row.departmentName()))
                        .toList();
        return new CurrentAccountResponse(user.getUsername(), fullName, user.getRole(), departments,
                Boolean.TRUE.equals(user.getMfaEnrolled()));
    }
}
