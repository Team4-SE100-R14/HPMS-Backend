package com.hpms.service.account.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.response.account.PatientAccountAdminResponse;
import com.hpms.dto.response.account.PatientTemporaryPasswordResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.AccountStatus;
import com.hpms.enums.PiiField;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.AccountAdministration;
import com.hpms.service.account.PatientAccountAdminService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.AuditJson;
import com.hpms.util.VietnameseText;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PatientAccountAdminServiceImpl implements PatientAccountAdminService {

    private static final Logger log = LoggerFactory.getLogger(PatientAccountAdminServiceImpl.class);
    private static final String ENTITY = AuditConstants.ENTITY_PATIENT_ACCOUNT;
    private static final int MAX_LOCK_REASON_LENGTH = 500;

    private final PatientRepository patientRepository;
    private final HealthRecordRepository healthRecordRepository;
    private final AccountAdministration administration;
    private final AccountAuditRecorder audit;
    private final PiiProtector protector;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public PatientAccountAdminServiceImpl(PatientRepository patientRepository,
                                          HealthRecordRepository healthRecordRepository,
                                          AccountAdministration administration,
                                          AccountAuditRecorder audit,
                                          PiiProtector protector,
                                          Clock clock,
                                          PlatformTransactionManager transactionManager) {
        this.patientRepository = patientRepository;
        this.healthRecordRepository = healthRecordRepository;
        this.administration = administration;
        this.audit = audit;
        this.protector = protector;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PatientAccountAdminResponse> list(Query query, Pageable pageable) {
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("patientId")));
        Page<Patient> patients = patientRepository.findAll(specification(query), sorted);
        List<String> patientIds = patients.getContent().stream().map(Patient::getPatientId).toList();
        Map<String, HealthRecord> recordsByPatient = patientIds.isEmpty()
                ? Map.of()
                : healthRecordRepository.findByPatient_PatientIdIn(patientIds).stream()
                        .collect(Collectors.toMap(hr -> hr.getPatient().getPatientId(), Function.identity(),
                                (first, second) -> first));
        return patients.map(patient -> toResponse(patient, recordsByPatient.get(patient.getPatientId())));
    }

    @Override
    @Transactional(readOnly = true)
    public PatientAccountAdminResponse get(String patientCode) {
        Patient patient = requirePatient(patientCode);
        HealthRecord record = healthRecordRepository.findByPatient_PatientId(patient.getPatientId()).orElse(null);
        return toResponse(patient, record);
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

    @Override
    public PatientAccountAdminResponse lockHealthRecord(String patientCode, String reason, String actorUserId) {
        String trimmedReason = reason == null ? "" : reason.strip();
        if (trimmedReason.isEmpty() || trimmedReason.length() > MAX_LOCK_REASON_LENGTH) {
            recordHealthRecordLockRefusal(actorUserId, patientCode, SystemErrorCode.INVALID_PARAMETER.code());
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Lý do khóa hồ sơ sức khỏe phải từ 1 đến " + MAX_LOCK_REASON_LENGTH + " ký tự");
        }
        String[] auditTarget = { patientCode };
        try {
            return transaction.execute(status -> {
                Patient patient = requirePatient(patientCode);
                HealthRecord record = healthRecordRepository.findByPatientIdForUpdate(patient.getPatientId())
                        .orElseThrow(() -> new AppException(PatientErrorCode.HEALTH_RECORD_NOT_FOUND));
                auditTarget[0] = record.getRecordId();
                if (record.isLocked()) {
                    throw new AppException(PatientErrorCode.HEALTH_RECORD_ALREADY_LOCKED);
                }

                String previousStatus = record.getStatus();
                Instant now = clock.instant();
                record.setStatus(InpatientConstants.LOCKED_HEALTH_RECORD_STATUS);
                record.setLockReason(trimmedReason);
                record.setLockedAt(now);
                record.setLockedBy(actorUserId);
                record.setUpdatedAt(now);
                healthRecordRepository.saveAndFlush(record);

                audit.record(actorUserId, AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_HEALTH_RECORD,
                        record.getRecordId(),
                        AuditJson.object()
                                .put("patientId", patient.getPatientId())
                                .change("status", previousStatus, InpatientConstants.LOCKED_HEALTH_RECORD_STATUS)
                                .put("reason", trimmedReason)
                                .build());
                log.info("Health record {} of patient {} permanently locked by user ID: {}",
                        record.getRecordId(), patient.getPatientId(), actorUserId);
                return toResponse(patient, record);
            });
        } catch (AppException refusal) {
            recordHealthRecordLockRefusal(actorUserId, auditTarget[0], refusal.getCode());
            throw refusal;
        }
    }

    private void recordHealthRecordLockRefusal(String actorUserId, String targetId, String reasonCode) {
        String safeTarget = targetId == null ? "UNKNOWN"
                : (targetId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                        ? targetId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : targetId);
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_HEALTH_RECORD,
                safeTarget, AuditJson.object().put("reason", reasonCode).build());
    }

    private PatientAccountAdminResponse toResponse(Patient patient, HealthRecord record) {
        UserAccount account = patient.getUser();
        String phoneMasked = protector.maskedView(PiiField.PHONE_NUMBER, patient.getPhoneNumber());
        String citizenIdMasked = protector.maskedView(PiiField.CITIZEN_ID, patient.getCitizenId());
        String healthRecordId = record == null ? null : record.getRecordId();
        String healthRecordStatus = record == null ? null : record.getStatus();
        String healthRecordLockReason = record == null ? null : record.getLockReason();
        Instant healthRecordLockedAt = record == null ? null : record.getLockedAt();
        if (account == null) {
            return new PatientAccountAdminResponse(patient.getPatientId(), patient.getFullName(), "NO_ACCOUNT",
                    false, 0, false, null, null, phoneMasked, citizenIdMasked,
                    healthRecordId, healthRecordStatus, healthRecordLockReason, healthRecordLockedAt);
        }
        return new PatientAccountAdminResponse(patient.getPatientId(), patient.getFullName(),
                AccountStatus.of(Boolean.TRUE.equals(account.getIsActive())).name(),
                Boolean.TRUE.equals(account.getMfaEnrolled()),
                account.getRecoveryCodeRemaining() == null ? 0 : account.getRecoveryCodeRemaining(),
                Boolean.TRUE.equals(account.getMustChangePassword()),
                account.getLastLoginAt(), account.getCreatedAt(), phoneMasked, citizenIdMasked,
                healthRecordId, healthRecordStatus, healthRecordLockReason, healthRecordLockedAt);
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
