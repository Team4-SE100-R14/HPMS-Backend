package com.hpms.service.impl;

import com.hpms.dto.response.PatientAccountAdminResponse;
import com.hpms.dto.response.PatientTemporaryPasswordResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.PatientRepository;
import com.hpms.service.AccountAdministration;
import com.hpms.service.PatientAccountAdminService;
import com.hpms.service.security.AccountAuditRecorder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientAccountAdminServiceImpl implements PatientAccountAdminService {

    private static final String ENTITY = AccountAuditRecorder.ENTITY_PATIENT_ACCOUNT;

    private final PatientRepository patientRepository;
    private final AccountAdministration administration;

    public PatientAccountAdminServiceImpl(PatientRepository patientRepository, AccountAdministration administration) {
        this.patientRepository = patientRepository;
        this.administration = administration;
    }

    @Override
    @Transactional(readOnly = true)
    public PatientAccountAdminResponse get(String patientCode) {
        Patient patient = requirePatient(patientCode);
        UserAccount account = patient.getUser();
        if (account == null) {
            return new PatientAccountAdminResponse(patient.getPatientId(), patient.getFullName(), "NO_ACCOUNT",
                    false, 0, false, null, null);
        }
        return new PatientAccountAdminResponse(patient.getPatientId(), patient.getFullName(),
                Boolean.TRUE.equals(account.getIsActive()) ? "ACTIVE" : "LOCKED",
                Boolean.TRUE.equals(account.getMfaEnrolled()),
                account.getRecoveryCodeRemaining() == null ? 0 : account.getRecoveryCodeRemaining(),
                Boolean.TRUE.equals(account.getMustChangePassword()),
                account.getLastLoginAt(), account.getCreatedAt());
    }

    @Override
    @Transactional
    public void lock(String patientCode, String reason, String actorUserId) {
        administration.lock(requireAccount(requirePatient(patientCode)), ENTITY, patientCode, reason, actorUserId);
    }

    @Override
    @Transactional
    public void unlock(String patientCode, String actorUserId) {
        administration.unlock(requireAccount(requirePatient(patientCode)), ENTITY, patientCode, actorUserId);
    }

    @Override
    @Transactional
    public PatientTemporaryPasswordResponse resetPassword(String patientCode, String actorUserId) {
        String temporaryPassword = administration.resetPassword(
                requireAccount(requirePatient(patientCode)), ENTITY, patientCode, actorUserId);
        return new PatientTemporaryPasswordResponse(patientCode, temporaryPassword);
    }

    @Override
    @Transactional
    public void resetMfa(String patientCode, String reason, String actorUserId) {
        administration.resetMfa(requireAccount(requirePatient(patientCode)), ENTITY, patientCode, reason, actorUserId);
    }

    private Patient requirePatient(String patientCode) {
        return patientRepository.findById(patientCode)
                .orElseThrow(() -> new AppException(PatientErrorCode.PATIENT_NOT_FOUND));
    }

    private static UserAccount requireAccount(Patient patient) {
        UserAccount account = patient.getUser();
        if (account == null) {
            throw new AppException(AccountErrorCode.PATIENT_HAS_NO_ACCOUNT);
        }
        return account;
    }
}
