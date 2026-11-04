package com.hpms.service.impl;

import com.hpms.dto.request.CreateStaffAccountRequest;
import com.hpms.dto.request.UpdateStaffAccountRequest;
import com.hpms.dto.response.StaffAccountCreatedResponse;
import com.hpms.dto.response.StaffAccountResponse;
import com.hpms.dto.response.TemporaryPasswordResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.StaffDepartment;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.DepartmentRepository;
import com.hpms.repository.MedicalStaffRepository;
import com.hpms.repository.MfaRecoveryCodeRepository;
import com.hpms.repository.StaffDepartmentRepository;
import com.hpms.repository.UserAccountRepository;
import com.hpms.service.CodeGenerator;
import com.hpms.service.SessionService;
import com.hpms.service.StaffAccountService;
import com.hpms.service.security.AccountAuditRecorder;
import com.hpms.service.security.LoginAttemptTracker;
import com.hpms.service.security.TemporaryPasswordGenerator;
import com.hpms.service.security.pii.PiiField;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.ProtectedPii;
import com.hpms.util.AuditJson;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StaffAccountServiceImpl implements StaffAccountService {

    private static final Logger log = LoggerFactory.getLogger(StaffAccountServiceImpl.class);

    static final String STAFF_CODE_PREFIX = "NV";
    static final int MIN_MFA_RESET_REASON_LENGTH = 10;
    private static final Set<String> CREATABLE_ROLES =
            Set.of("DOCTOR", "NURSE", "PARACLINICAL_TECHNICIAN", "RECEPTIONIST");

    private final UserAccountRepository userRepository;
    private final MedicalStaffRepository staffRepository;
    private final StaffDepartmentRepository staffDepartmentRepository;
    private final DepartmentRepository departmentRepository;
    private final MfaRecoveryCodeRepository recoveryCodeRepository;
    private final CodeGenerator codeGenerator;
    private final PiiProtector protector;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator passwordGenerator;
    private final SessionService sessionService;
    private final LoginAttemptTracker loginAttempts;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public StaffAccountServiceImpl(UserAccountRepository userRepository,
                                   MedicalStaffRepository staffRepository,
                                   StaffDepartmentRepository staffDepartmentRepository,
                                   DepartmentRepository departmentRepository,
                                   MfaRecoveryCodeRepository recoveryCodeRepository,
                                   CodeGenerator codeGenerator,
                                   PiiProtector protector,
                                   PasswordEncoder passwordEncoder,
                                   TemporaryPasswordGenerator passwordGenerator,
                                   SessionService sessionService,
                                   LoginAttemptTracker loginAttempts,
                                   AccountAuditRecorder audit,
                                   Clock clock) {
        this.userRepository = userRepository;
        this.staffRepository = staffRepository;
        this.staffDepartmentRepository = staffDepartmentRepository;
        this.departmentRepository = departmentRepository;
        this.recoveryCodeRepository = recoveryCodeRepository;
        this.codeGenerator = codeGenerator;
        this.protector = protector;
        this.passwordEncoder = passwordEncoder;
        this.passwordGenerator = passwordGenerator;
        this.sessionService = sessionService;
        this.loginAttempts = loginAttempts;
        this.audit = audit;
        this.clock = clock;
    }

    // ------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public StaffAccountCreatedResponse create(CreateStaffAccountRequest request, String actorUserId) {
        if (!CREATABLE_ROLES.contains(request.role())) {
            throw new AppException(AccountErrorCode.ROLE_NOT_ALLOWED);
        }
        Map<String, Department> departments = requireDepartments(request.departmentCodes());
        List<String> departmentCodes = new ArrayList<>(departments.keySet());

        ProtectedPii phone = protector.protect(PiiField.PHONE_NUMBER, request.phoneNumber());
        ProtectedPii citizenId = protector.protect(PiiField.CITIZEN_ID, request.citizenId());
        if (staffRepository.existsByPhoneNumberHash(phone.hash())) {
            throw new AppException(AccountErrorCode.PHONE_ALREADY_USED);
        }
        if (citizenId.hash() != null && staffRepository.existsByCitizenIdHash(citizenId.hash())) {
            throw new AppException(AccountErrorCode.CITIZEN_ID_ALREADY_USED);
        }

        String staffId = codeGenerator.next(STAFF_CODE_PREFIX);
        String temporaryPassword = passwordGenerator.generate();
        UserAccount account = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID())
                .username(staffId)
                .passwordHash(passwordEncoder.encode(temporaryPassword))
                .role(request.role())
                .isActive(true)
                .mfaEnabled(true)
                .mfaEnrolled(false)
                .recoveryCodeRemaining(0)
                .mustChangePassword(true)
                .build());

        MedicalStaff staff = MedicalStaff.builder()
                .staffId(staffId)
                .account(account)
                .fullName(request.fullName().strip())
                .dateOfBirth(request.dateOfBirth())
                .gender(request.gender())
                .address(request.address().strip())
                .role(request.role())
                .department(departments.get(departmentCodes.get(0)))
                .citizenId(citizenId.ciphertext()).citizenIdHash(citizenId.hash()).citizenIdMasked(citizenId.masked())
                .phoneNumber(phone.ciphertext()).phoneNumberHash(phone.hash()).phoneNumberMasked(phone.masked())
                .build();
        saveStaff(staff);
        assignDepartments(staff, departments.values());

        audit.record(actorUserId, AccountAuditRecorder.ACTION_ADD, AccountAuditRecorder.ENTITY_STAFF_ACCOUNT,
                staffId, AuditJson.object().put("role", request.role()).put("departments", departmentCodes).build());
        log.info("Staff account {} created by user ID: {}", staffId, actorUserId);
        return new StaffAccountCreatedResponse(toResponse(staff, departmentCodes), temporaryPassword);
    }

    // ------------------------------------------------------------------
    // Read
    // ------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public StaffAccountResponse get(String staffId) {
        MedicalStaff staff = requireStaff(staffId);
        return toResponse(staff, departmentCodesOf(List.of(staffId)).getOrDefault(staffId, List.of()));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<StaffAccountResponse> list(Query query, Pageable pageable) {
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("staffId")));
        Page<MedicalStaff> page = staffRepository.findAll(specification(query), sorted);
        Map<String, List<String>> departments = departmentCodesOf(
                page.getContent().stream().map(MedicalStaff::getStaffId).toList());
        return page.map(staff -> toResponse(staff, departments.getOrDefault(staff.getStaffId(), List.of())));
    }

    // ------------------------------------------------------------------
    // Update
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public StaffAccountResponse update(String staffId, UpdateStaffAccountRequest request, String actorUserId) {
        if (request.isEmpty()) {
            throw new AppException(AccountErrorCode.NOTHING_TO_UPDATE);
        }
        MedicalStaff staff = requireStaff(staffId);
        AuditJson diff = AuditJson.object();

        if (request.fullName() != null) {
            String fullName = request.fullName().strip();
            if (!fullName.equals(staff.getFullName())) {
                diff.change("fullName", staff.getFullName(), fullName);
                staff.setFullName(fullName);
            }
        }
        if (request.dateOfBirth() != null && !request.dateOfBirth().equals(staff.getDateOfBirth())) {
            diff.change("dateOfBirth", String.valueOf(staff.getDateOfBirth()), request.dateOfBirth().toString());
            staff.setDateOfBirth(request.dateOfBirth());
        }
        if (request.gender() != null && !request.gender().equals(staff.getGender())) {
            diff.change("gender", staff.getGender(), request.gender());
            staff.setGender(request.gender());
        }
        if (request.address() != null) {
            String address = request.address().strip();
            if (!address.equals(staff.getAddress())) {
                diff.change("address", staff.getAddress(), address);
                staff.setAddress(address);
            }
        }
        if (request.phoneNumber() != null) {
            ProtectedPii phone = protector.protect(PiiField.PHONE_NUMBER, request.phoneNumber());
            if (!Objects.equals(phone.hash(), staff.getPhoneNumberHash())) {
                staffRepository.findByPhoneNumberHash(phone.hash())
                        .filter(other -> !other.getStaffId().equals(staffId))
                        .ifPresent(other -> {
                            throw new AppException(AccountErrorCode.PHONE_ALREADY_USED);
                        });
                staff.setPhoneNumber(phone.ciphertext());
                staff.setPhoneNumberHash(phone.hash());
                staff.setPhoneNumberMasked(phone.masked());
                diff.changed("phoneNumber");
            }
        }
        if (request.citizenId() != null) {
            ProtectedPii citizenId = protector.protect(PiiField.CITIZEN_ID, request.citizenId());
            if (!Objects.equals(citizenId.hash(), staff.getCitizenIdHash())) {
                if (citizenId.hash() != null) {
                    staffRepository.findByCitizenIdHash(citizenId.hash())
                            .filter(other -> !other.getStaffId().equals(staffId))
                            .ifPresent(other -> {
                                throw new AppException(AccountErrorCode.CITIZEN_ID_ALREADY_USED);
                            });
                }
                staff.setCitizenId(citizenId.ciphertext());
                staff.setCitizenIdHash(citizenId.hash());
                staff.setCitizenIdMasked(citizenId.masked());
                diff.changed("citizenId");
            }
        }
        if (request.departmentCodes() != null) {
            Map<String, Department> departments = requireDepartments(request.departmentCodes());
            List<String> before = departmentCodesOf(List.of(staffId)).getOrDefault(staffId, List.of());
            List<String> after = new ArrayList<>(departments.keySet());
            if (!new LinkedHashSet<>(before).equals(new LinkedHashSet<>(after))) {
                staffDepartmentRepository.deleteByStaff_StaffId(staffId);
                staffDepartmentRepository.flush();
                staff.setDepartment(departments.get(after.get(0)));
                assignDepartments(staff, departments.values());
                diff.nested("departments", AuditJson.object().put("from", before).put("to", after));
            }
        }

        if (!diff.isEmpty()) {
            staff.setUpdatedAt(clock.instant());
            saveStaff(staff);
            audit.record(actorUserId, AccountAuditRecorder.ACTION_UPDATE, AccountAuditRecorder.ENTITY_STAFF_ACCOUNT,
                    staffId, diff.build());
        }
        return toResponse(staff, departmentCodesOf(List.of(staffId)).getOrDefault(staffId, List.of()));
    }

    // ------------------------------------------------------------------
    // Lock, unlock and credential resets
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public void lock(String staffId, String reason, String actorUserId) {
        MedicalStaff staff = requireStaff(staffId);
        UserAccount account = requireAccount(staff);
        refuseSelf(account, actorUserId, AccountAuditRecorder.ACTION_LOCK, staffId,
                "Quản trị viên không được tự khoá tài khoản của chính mình.");
        if (!Boolean.TRUE.equals(account.getIsActive())) {
            throw new AppException(AccountErrorCode.ACCOUNT_ALREADY_LOCKED);
        }

        account.setIsActive(false);
        userRepository.save(account);
        sessionService.endAllSessions(account.getUserId());
        audit.record(actorUserId, AccountAuditRecorder.ACTION_LOCK, AccountAuditRecorder.ENTITY_STAFF_ACCOUNT,
                staffId, AuditJson.object().put("reason", reason.strip()).build());
        log.info("Staff account {} locked by user ID: {}", staffId, actorUserId);
    }

    @Override
    @Transactional
    public void unlock(String staffId, String actorUserId) {
        MedicalStaff staff = requireStaff(staffId);
        UserAccount account = requireAccount(staff);
        if (Boolean.TRUE.equals(account.getIsActive())) {
            throw new AppException(AccountErrorCode.ACCOUNT_NOT_LOCKED);
        }

        account.setIsActive(true);
        userRepository.save(account);
        loginAttempts.reset(account.getUserId());
        audit.record(actorUserId, AccountAuditRecorder.ACTION_UPDATE, AccountAuditRecorder.ENTITY_STAFF_ACCOUNT,
                staffId, AuditJson.object().put("action", "unlock").build());
        log.info("Staff account {} unlocked by user ID: {}", staffId, actorUserId);
    }

    @Override
    @Transactional
    public TemporaryPasswordResponse resetPassword(String staffId, String actorUserId) {
        MedicalStaff staff = requireStaff(staffId);
        UserAccount account = requireAccount(staff);
        refuseSelf(account, actorUserId, AccountAuditRecorder.ACTION_UPDATE, staffId,
                "Quản trị viên không được tự đặt lại mật khẩu của chính mình. Hãy dùng chức năng đổi mật khẩu.");

        String temporaryPassword = passwordGenerator.generate();
        account.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        account.setMustChangePassword(true);
        userRepository.save(account);
        sessionService.endAllSessions(account.getUserId());
        audit.record(actorUserId, AccountAuditRecorder.ACTION_UPDATE, AccountAuditRecorder.ENTITY_STAFF_ACCOUNT,
                staffId, AuditJson.object().put("action", "resetPassword").build());
        log.info("Password of staff account {} reset by user ID: {}", staffId, actorUserId);
        return new TemporaryPasswordResponse(staffId, temporaryPassword);
    }

    @Override
    @Transactional
    public void resetMfa(String staffId, String reason, String actorUserId) {
        MedicalStaff staff = requireStaff(staffId);
        UserAccount account = requireAccount(staff);
        refuseSelf(account, actorUserId, AccountAuditRecorder.ACTION_RESET_MFA, staffId,
                "Quy tắc an ninh: Quản trị viên không được phép tự đặt lại xác thực 2 bước cho chính mình. "
                        + "Thao tác này phải do một Quản trị viên khác thực hiện.");
        String justification = reason.strip();
        if (justification.length() < MIN_MFA_RESET_REASON_LENGTH) {
            throw new AppException(AccountErrorCode.REASON_TOO_SHORT);
        }

        account.setMfaEnrolled(false);
        account.setMfaSecretEncrypted(null);
        account.setRecoveryCodeRemaining(0);
        userRepository.save(account);
        recoveryCodeRepository.deleteByUser_UserId(account.getUserId());
        sessionService.endAllSessions(account.getUserId());
        audit.record(actorUserId, AccountAuditRecorder.ACTION_RESET_MFA, AccountAuditRecorder.ENTITY_STAFF_ACCOUNT,
                staffId, AuditJson.object().put("reason", justification).build());
        log.info("MFA of staff account {} reset by user ID: {}", staffId, actorUserId);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private MedicalStaff requireStaff(String staffId) {
        return staffRepository.findById(staffId)
                .orElseThrow(() -> new AppException(AccountErrorCode.STAFF_NOT_FOUND));
    }

    private static UserAccount requireAccount(MedicalStaff staff) {
        UserAccount account = staff.getAccount();
        if (account == null) {
            throw new AppException(AccountErrorCode.STAFF_HAS_NO_ACCOUNT);
        }
        return account;
    }

    /** An administrator may not use these actions on their own account; the attempt is recorded. */
    private void refuseSelf(UserAccount target, String actorUserId, String action, String staffId, String message) {
        if (target.getUserId().equals(actorUserId)) {
            audit.recordRefusal(actorUserId, action, AccountAuditRecorder.ENTITY_STAFF_ACCOUNT, staffId,
                    AuditJson.object().put("reason", "SELF_MANAGEMENT").build());
            throw new AppException(AccountErrorCode.SELF_MANAGEMENT_FORBIDDEN, message);
        }
    }

    /** The departments for the codes, in the order given and without repeats; all must exist and be active. */
    private Map<String, Department> requireDepartments(Collection<String> codes) {
        Set<String> distinct = new LinkedHashSet<>();
        for (String code : codes) {
            distinct.add(code.strip());
        }
        Map<String, Department> found = departmentRepository.findAllById(distinct).stream()
                .filter(department -> Boolean.TRUE.equals(department.getIsActive()))
                .collect(Collectors.toMap(Department::getDepartmentCode, Function.identity()));
        Map<String, Department> ordered = new java.util.LinkedHashMap<>();
        for (String code : distinct) {
            Department department = found.get(code);
            if (department == null) {
                throw new AppException(AccountErrorCode.DEPARTMENT_NOT_FOUND,
                        "Khoa/phòng không tồn tại hoặc đã ngừng hoạt động: " + code);
            }
            ordered.put(code, department);
        }
        return ordered;
    }

    private void assignDepartments(MedicalStaff staff, Collection<Department> departments) {
        staffDepartmentRepository.saveAll(departments.stream()
                .map(department -> StaffDepartment.builder()
                        .id("sd_" + UUID.randomUUID()).staff(staff).department(department).build())
                .toList());
    }

    /** A race between two requests with the same phone or citizen id ends at the database's UNIQUE constraints. */
    private void saveStaff(MedicalStaff staff) {
        try {
            staffRepository.saveAndFlush(staff);
        } catch (DataIntegrityViolationException e) {
            throw new AppException(SystemErrorCode.RESOURCE_CONFLICT,
                    "Số điện thoại hoặc số CCCD đã được sử dụng bởi nhân viên khác", e);
        }
    }

    private Map<String, List<String>> departmentCodesOf(Collection<String> staffIds) {
        if (staffIds.isEmpty()) {
            return Map.of();
        }
        return staffDepartmentRepository.findByStaff_StaffIdIn(staffIds).stream()
                .sorted(Comparator.comparing(sd -> sd.getDepartment().getDepartmentCode()))
                .collect(Collectors.groupingBy(sd -> sd.getStaff().getStaffId(),
                        Collectors.mapping(sd -> sd.getDepartment().getDepartmentCode(), Collectors.toList())));
    }

    private static StaffAccountResponse toResponse(MedicalStaff staff, List<String> departmentCodes) {
        UserAccount account = staff.getAccount();
        String status = account == null ? "NO_ACCOUNT" : Boolean.TRUE.equals(account.getIsActive()) ? "ACTIVE" : "LOCKED";
        return new StaffAccountResponse(
                staff.getStaffId(), staff.getFullName(), staff.getDateOfBirth(), staff.getGender(), staff.getAddress(),
                staff.getRole(), status, departmentCodes, staff.getCitizenIdMasked(), staff.getPhoneNumberMasked(),
                account != null && Boolean.TRUE.equals(account.getMfaEnrolled()),
                account == null || account.getRecoveryCodeRemaining() == null ? 0 : account.getRecoveryCodeRemaining(),
                account != null && Boolean.TRUE.equals(account.getMustChangePassword()),
                account == null ? null : account.getLastLoginAt(),
                staff.getCreatedAt());
    }

    private Specification<MedicalStaff> specification(Query query) {
        return (root, criteria, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (query.role() != null) {
                predicates.add(cb.equal(root.get("role"), query.role()));
            }
            if (query.status() != null) {
                Join<MedicalStaff, UserAccount> account = root.join("account", JoinType.LEFT);
                predicates.add(cb.equal(account.get("isActive"), "ACTIVE".equals(query.status())));
            }
            if (query.departmentCode() != null) {
                Subquery<String> assigned = criteria.subquery(String.class);
                Root<StaffDepartment> link = assigned.from(StaffDepartment.class);
                assigned.select(link.get("id")).where(
                        cb.equal(link.get("staff"), root),
                        cb.equal(link.get("department").get("departmentCode"), query.departmentCode()));
                predicates.add(cb.exists(assigned));
            }
            if (query.text() != null) {
                String text = query.text().strip();
                String pattern = "%" + escapeLike(text.toLowerCase(Locale.ROOT)) + "%";
                List<Predicate> any = new ArrayList<>();
                any.add(cb.like(cb.lower(root.get("staffId")), pattern, '\\'));
                any.add(cb.like(cb.lower(root.get("fullName")), pattern, '\\'));
                // Phone and citizen id are encrypted; they can only be found by typing the whole number.
                if (text.matches("\\d{10}")) {
                    any.add(cb.equal(root.get("phoneNumberHash"), protector.searchHash(PiiField.PHONE_NUMBER, text)));
                } else if (text.matches("\\d{12}")) {
                    any.add(cb.equal(root.get("citizenIdHash"), protector.searchHash(PiiField.CITIZEN_ID, text)));
                }
                predicates.add(cb.or(any.toArray(Predicate[]::new)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
