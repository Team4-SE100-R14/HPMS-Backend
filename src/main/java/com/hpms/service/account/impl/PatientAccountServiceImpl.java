package com.hpms.service.account.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.account.RegisterPatientAccountRequest;
import com.hpms.dto.response.account.PatientAccountResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.enums.Role;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.PatientAccountService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.ratelimit.AttemptLimiter;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class PatientAccountServiceImpl implements PatientAccountService {

    private static final Logger log = LoggerFactory.getLogger(PatientAccountServiceImpl.class);

    private final PatientRepository patientRepository;
    private final UserAccountRepository userRepository;
    private final PiiProtector protector;
    private final PasswordEncoder passwordEncoder;
    private final AttemptLimiter limiter;
    private final AccountAuditRecorder audit;

    public PatientAccountServiceImpl(PatientRepository patientRepository,
                                     UserAccountRepository userRepository,
                                     PiiProtector protector,
                                     PasswordEncoder passwordEncoder,
                                     AttemptLimiter limiter,
                                     AccountAuditRecorder audit) {
        this.patientRepository = patientRepository;
        this.userRepository = userRepository;
        this.protector = protector;
        this.passwordEncoder = passwordEncoder;
        this.limiter = limiter;
        this.audit = audit;
    }

    @Override
    @Transactional
    public PatientAccountResponse register(RegisterPatientAccountRequest request, String clientAddress) {
        String patientCode = request.patientCode().strip();

        // Counted before anything is looked up, so guessing is limited whether or not the code exists. The
        // non-short-circuit "|" is deliberate: both counters advance on every attempt, so rotating addresses
        // still exhausts the per-code limit and rotating codes still exhausts the per-address limit.
        if (!limiter.tryAcquire("patient-registration:address:" + clientAddress,
                AccountConstants.MAX_ATTEMPTS_PER_ADDRESS, AccountConstants.ADDRESS_WINDOW)
                | !limiter.tryAcquire("patient-registration:code:" + patientCode, AccountConstants.MAX_ATTEMPTS_PER_CODE, AccountConstants.CODE_WINDOW)) {
            log.warn("Too many patient registration attempts for patient code: {}", patientCode);
            throw new AppException(AccountErrorCode.TOO_MANY_ATTEMPTS);
        }

        Patient patient = patientRepository.findById(patientCode).orElse(null);
        String submittedHash = protector.searchHash(PiiField.CITIZEN_ID, request.citizenId());
        if (!matches(patient, request, submittedHash)) {
            log.info("Patient registration rejected for patient code: {}", patientCode);
            throw new AppException(AccountErrorCode.REGISTRATION_REJECTED);
        }

        UserAccount account;
        try {
            account = userRepository.saveAndFlush(UserAccount.builder()
                    .userId("usr_" + UUID.randomUUID())
                    // The patient code is unique, so a second registration for the same record fails here
                    .username(patient.getPatientId())
                    .passwordHash(passwordEncoder.encode(request.password()))
                    .role(Role.PATIENT.name())
                    .isActive(true)
                    .mfaEnabled(true)
                    .mfaEnrolled(false)
                    .recoveryCodeRemaining(0)
                    .mustChangePassword(false)
                    .build());
        } catch (DataIntegrityViolationException e) {
            throw new AppException(AccountErrorCode.REGISTRATION_REJECTED, e);
        }
        patient.setUser(account);
        patientRepository.save(patient);

        audit.record(account.getUserId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PATIENT_ACCOUNT,
                patient.getPatientId(),
                AuditJson.object()
                        .put("channel", "self-registration")
                        .put("healthDataConsent", "true")
                        .build());
        log.info("Patient account created for patient code: {}", patient.getPatientId());
        return new PatientAccountResponse(patient.getPatientId(), account.getUsername());
    }

    /** The record exists, has no login yet, and both identifying details agree with what was submitted. */
    private static boolean matches(Patient patient, RegisterPatientAccountRequest request, String submittedHash) {
        return patient != null
                && patient.getUser() == null
                && request.dateOfBirth().equals(patient.getDateOfBirth())
                && patient.getCitizenIdHash() != null
                && Objects.equals(patient.getCitizenIdHash(), submittedHash);
    }
}
