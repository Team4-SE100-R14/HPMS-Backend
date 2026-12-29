package com.hpms.service.account.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.account.CreateStaffAccountRequest;
import com.hpms.dto.request.account.UpdateStaffAccountRequest;
import com.hpms.dto.response.account.StaffAccountCreatedResponse;
import com.hpms.dto.response.account.StaffAccountResponse;
import com.hpms.dto.response.account.TemporaryPasswordResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.StaffDepartment;
import com.hpms.entity.auth.UserAccount;
import com.hpms.enums.AccountStatus;
import com.hpms.enums.DepartmentType;
import com.hpms.enums.PiiField;
import com.hpms.enums.Role;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.StaffDepartmentRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.account.AccountAdministration;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.account.StaffAccountService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.password.TemporaryPasswordGenerator;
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


    private final UserAccountRepository userRepository;
    private final MedicalStaffRepository staffRepository;
    private final StaffDepartmentRepository staffDepartmentRepository;
    private final DepartmentRepository departmentRepository;
    private final CodeGenerator codeGenerator;
    private final PiiProtector protector;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator passwordGenerator;
    private final AccountAdministration administration;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public StaffAccountServiceImpl(UserAccountRepository userRepository,
                                   MedicalStaffRepository staffRepository,
                                   StaffDepartmentRepository staffDepartmentRepository,
                                   DepartmentRepository departmentRepository,
                                   CodeGenerator codeGenerator,
                                   PiiProtector protector,
                                   PasswordEncoder passwordEncoder,
                                   TemporaryPasswordGenerator passwordGenerator,
                                   AccountAdministration administration,
                                   AccountAuditRecorder audit,
                                   Clock clock) {
        this.userRepository = userRepository;
        this.staffRepository = staffRepository;
        this.staffDepartmentRepository = staffDepartmentRepository;
        this.departmentRepository = departmentRepository;
        this.codeGenerator = codeGenerator;
        this.protector = protector;
        this.passwordEncoder = passwordEncoder;
        this.passwordGenerator = passwordGenerator;
        this.administration = administration;
        this.audit = audit;
        this.clock = clock;
    }

    // ------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public StaffAccountCreatedResponse create(CreateStaffAccountRequest request, String actorUserId) {
        if (!Role.isCreatableStaffRole(request.role())) {
            throw new AppException(AccountErrorCode.ROLE_NOT_ALLOWED);
        }
        Map<String, Department> departments = requireDepartments(request.departmentCodes());
        requireRoleDepartmentCompatibility(request.role(), departments.values());
        List<String> departmentCodes = new ArrayList<>(departments.keySet());

        ProtectedPii phone = protector.protect(PiiField.PHONE_NUMBER, request.phoneNumber());
        ProtectedPii citizenId = protector.protect(PiiField.CITIZEN_ID, request.citizenId());
        if (staffRepository.existsByPhoneNumberHash(phone.hash())) {
            throw new AppException(AccountErrorCode.PHONE_ALREADY_USED);
        }
        if (citizenId.hash() != null && staffRepository.existsByCitizenIdHash(citizenId.hash())) {
            throw new AppException(AccountErrorCode.CITIZEN_ID_ALREADY_USED);
        }

        String staffId = codeGenerator.next(AccountConstants.STAFF_CODE_PREFIX);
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
                .citizenId(citizenId.ciphertext()).citizenIdHash(citizenId.hash())
                .phoneNumber(phone.ciphertext()).phoneNumberHash(phone.hash())
                .build();
        saveStaff(staff);
        assignDepartments(staff, departments.values());

        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_STAFF_ACCOUNT,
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
        // Lock the staff row FOR UPDATE so concurrent PATCH requests editing different fields serialize cleanly
        // under READ COMMITTED instead of silently overwriting each other (PO-01).
        MedicalStaff staff = staffRepository.findByIdForUpdate(staffId)
                .orElseThrow(() -> new AppException(AccountErrorCode.STAFF_NOT_FOUND));
        AuditJson diff = AuditJson.object();

        if (request.fullName() != null) {
            String fullName = request.fullName().strip();
            if (!fullName.equals(staff.getFullName())) {
                diff.changed("fullName"); // PII: record only that the field changed, not raw old/new values (PO-04)
                staff.setFullName(fullName);
            }
        }
        if (request.dateOfBirth() != null && !request.dateOfBirth().equals(staff.getDateOfBirth())) {
            diff.changed("dateOfBirth"); // PII: record only that the field changed, not raw old/new values (PO-04)
            staff.setDateOfBirth(request.dateOfBirth());
        }
        if (request.gender() != null && !request.gender().equals(staff.getGender())) {
            diff.change("gender", staff.getGender(), request.gender());
            staff.setGender(request.gender());
        }
        if (request.address() != null) {
            String address = request.address().strip();
            if (!address.equals(staff.getAddress())) {
                diff.changed("address"); // the address is PII: the audit trail says it changed, not what it was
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
                diff.changed("citizenId");
            }
        }
        if (request.departmentCodes() != null) {
            Map<String, Department> departments = requireDepartments(request.departmentCodes());
            requireRoleDepartmentCompatibility(staff.getRole(), departments.values());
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
            audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_STAFF_ACCOUNT,
                    staffId, diff.build());
        }
        return toResponse(staff, departmentCodesOf(List.of(staffId)).getOrDefault(staffId, List.of()));
    }

    // ------------------------------------------------------------------
    // Lock, unlock and credential resets (shared with patient accounts through AccountAdministration)
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public void lock(String staffId, String reason, String actorUserId) {
        UserAccount account = requireAccount(requireStaff(staffId));
        administration.lock(account, AuditConstants.ENTITY_STAFF_ACCOUNT, staffId, reason, actorUserId);
    }

    @Override
    @Transactional
    public void unlock(String staffId, String actorUserId) {
        UserAccount account = requireAccount(requireStaff(staffId));
        administration.unlock(account, AuditConstants.ENTITY_STAFF_ACCOUNT, staffId, actorUserId);
    }

    @Override
    @Transactional
    public TemporaryPasswordResponse resetPassword(String staffId, String actorUserId) {
        UserAccount account = requireAccount(requireStaff(staffId));
        String temporaryPassword = administration.resetPassword(
                account, AuditConstants.ENTITY_STAFF_ACCOUNT, staffId, actorUserId);
        return new TemporaryPasswordResponse(staffId, temporaryPassword);
    }

    @Override
    @Transactional
    public void resetMfa(String staffId, String reason, String actorUserId) {
        UserAccount account = requireAccount(requireStaff(staffId));
        administration.resetMfa(account, AuditConstants.ENTITY_STAFF_ACCOUNT, staffId, reason, actorUserId);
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

    /**
     * Enforces separation of duties between clinical staff and paraclinical technicians:
     * technicians belong strictly to PARACLINICAL departments, while clinical/front-desk roles cannot be assigned there.
     */
    private static void requireRoleDepartmentCompatibility(String role, Collection<Department> departments) {
        if (Role.PARACLINICAL_TECHNICIAN.name().equals(role)) {
            boolean hasNonParaclinical = departments.stream()
                    .anyMatch(dept -> !DepartmentType.PARACLINICAL.name().equals(dept.getDepartmentType()));
            if (hasNonParaclinical) {
                throw new AppException(AccountErrorCode.DEPARTMENT_ROLE_MISMATCH,
                        "Kỹ thuật viên cận lâm sàng chỉ được phân công vào khoa Cận lâm sàng.");
            }
            return;
        }
        if (Role.DOCTOR.name().equals(role)
                || Role.NURSE.name().equals(role)
                || Role.RECEPTIONIST.name().equals(role)) {
            boolean hasParaclinical = departments.stream()
                    .anyMatch(dept -> DepartmentType.PARACLINICAL.name().equals(dept.getDepartmentType()));
            if (hasParaclinical) {
                throw new AppException(AccountErrorCode.DEPARTMENT_ROLE_MISMATCH,
                        "Bác sĩ, Điều dưỡng và Nhân viên tiếp đón không được phân công vào khoa Cận lâm sàng.");
            }
        }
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
            if (isPhoneOrCitizenIdUniqueViolation(e)) {
                throw new AppException(SystemErrorCode.RESOURCE_CONFLICT,
                        "Số điện thoại hoặc số CCCD đã được sử dụng bởi nhân viên khác", e);
            }
            throw e;
        }
    }

    private static boolean isPhoneOrCitizenIdUniqueViolation(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            String msg = cause.getMessage();
            if (msg == null) {
                continue;
            }
            String lower = msg.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("phone_number_hash") || lower.contains("citizen_id_hash")
                    || (lower.contains("unique") && (lower.contains("phone") || lower.contains("citizen")))) {
                return true;
            }
        }
        return false;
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

    private StaffAccountResponse toResponse(MedicalStaff staff, List<String> departmentCodes) {
        UserAccount account = staff.getAccount();
        String status = account == null ? "NO_ACCOUNT" : AccountStatus.of(Boolean.TRUE.equals(account.getIsActive())).name();
        return new StaffAccountResponse(
                staff.getStaffId(), staff.getFullName(), staff.getDateOfBirth(), staff.getGender(), staff.getAddress(),
                staff.getRole(), status, departmentCodes,
                protector.maskedView(PiiField.CITIZEN_ID, staff.getCitizenId()),
                protector.maskedView(PiiField.PHONE_NUMBER, staff.getPhoneNumber()),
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
                predicates.add(cb.equal(account.get("isActive"), AccountStatus.ACTIVE.is(query.status())));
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
