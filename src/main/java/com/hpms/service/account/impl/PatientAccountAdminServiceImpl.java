package com.hpms.service.account.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.account.PatientAccountAdminResponse;
import com.hpms.dto.response.account.PatientTemporaryPasswordResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.AccountStatus;
import com.hpms.enums.PiiField;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.AccountAdministration;
import com.hpms.service.account.PatientAccountAdminService;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.VietnameseText;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class PatientAccountAdminServiceImpl implements PatientAccountAdminService {

    private static final String ENTITY = AuditConstants.ENTITY_PATIENT_ACCOUNT;

    private final PatientRepository patientRepository;
    private final AccountAdministration administration;
    private final PiiProtector protector;

    public PatientAccountAdminServiceImpl(PatientRepository patientRepository,
                                          AccountAdministration administration,
                                          PiiProtector protector) {
        this.patientRepository = patientRepository;
        this.administration = administration;
        this.protector = protector;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PatientAccountAdminResponse> list(Query query, Pageable pageable) {
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("patientId")));
        return patientRepository.findAll(specification(query), sorted).map(this::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public PatientAccountAdminResponse get(String patientCode) {
        return toResponse(requirePatient(patientCode));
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

    private PatientAccountAdminResponse toResponse(Patient patient) {
        UserAccount account = patient.getUser();
        String phoneMasked = protector.maskedView(PiiField.PHONE_NUMBER, patient.getPhoneNumber());
        String citizenIdMasked = protector.maskedView(PiiField.CITIZEN_ID, patient.getCitizenId());
        if (account == null) {
            return new PatientAccountAdminResponse(patient.getPatientId(), patient.getFullName(), "NO_ACCOUNT",
                    false, 0, false, null, null, phoneMasked, citizenIdMasked);
        }
        return new PatientAccountAdminResponse(patient.getPatientId(), patient.getFullName(),
                AccountStatus.of(Boolean.TRUE.equals(account.getIsActive())).name(),
                Boolean.TRUE.equals(account.getMfaEnrolled()),
                account.getRecoveryCodeRemaining() == null ? 0 : account.getRecoveryCodeRemaining(),
                Boolean.TRUE.equals(account.getMustChangePassword()),
                account.getLastLoginAt(), account.getCreatedAt(), phoneMasked, citizenIdMasked);
    }

    private Specification<Patient> specification(Query query) {
        return (root, criteria, cb) -> {
            if (criteria.getResultType() != Long.class && criteria.getResultType() != long.class) {
                root.fetch("user", JoinType.LEFT);
            }
            List<Predicate> predicates = new ArrayList<>();
            if (query != null && query.status() != null) {
                Join<Patient, UserAccount> user = root.join("user", JoinType.LEFT);
                if ("NO_ACCOUNT".equals(query.status())) {
                    predicates.add(cb.isNull(user.get("userId")));
                } else {
                    predicates.add(cb.equal(user.get("isActive"), AccountStatus.ACTIVE.is(query.status())));
                }
            }
            if (query != null && query.text() != null) {
                String text = query.text().strip();
                String compactDigits = text.replaceAll("\\s+", "");
                String lowerPattern = "%" + escapeLike(text.toLowerCase(Locale.ROOT)) + "%";
                String searchForm = VietnameseText.toSearchForm(text);
                List<Predicate> any = new ArrayList<>();
                any.add(cb.like(cb.lower(root.get("patientId")), lowerPattern, '\\'));
                any.add(cb.like(cb.lower(root.get("fullName")), lowerPattern, '\\'));
                if (!searchForm.isEmpty()) {
                    any.add(cb.like(root.get("fullNameSearch"), "%" + escapeLike(searchForm) + "%", '\\'));
                }
                if (compactDigits.matches("\\d{10}")) {
                    any.add(cb.equal(root.get("phoneNumberHash"),
                            protector.searchHash(PiiField.PHONE_NUMBER, compactDigits)));
                } else if (compactDigits.matches("\\d{12}")) {
                    any.add(cb.equal(root.get("citizenIdHash"),
                            protector.searchHash(PiiField.CITIZEN_ID, compactDigits)));
                }
                predicates.add(cb.or(any.toArray(Predicate[]::new)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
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
