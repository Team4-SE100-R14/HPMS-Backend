package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.auth.UpdateOwnStaffProfileRequest;
import com.hpms.dto.request.patient.AvatarUploadInitRequest;
import com.hpms.dto.response.auth.CurrentAccountResponse;
import com.hpms.dto.response.auth.CurrentAccountResponse.DepartmentInfo;
import com.hpms.dto.response.auth.OwnAccountProfileResponse;
import com.hpms.dto.response.patient.AvatarUploadInitResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.auth.CurrentAccountService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.ProtectedPii;
import com.hpms.service.storage.ObjectKeyPolicy;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.service.storage.StoredObject;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

@Service
public class CurrentAccountServiceImpl implements CurrentAccountService {

    private static final Logger log = LoggerFactory.getLogger(CurrentAccountServiceImpl.class);
    private static final String AVATAR_AREA = "avatars/account";
    private static final long MAX_AVATAR_BYTES = 5L * 1024 * 1024;
    private static final Map<String, String> ALLOWED_AVATAR_TYPES = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp"
    );

    private final UserAccountRepository userRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final PatientRepository patientRepository;
    @Nullable private final PiiProtector protector;
    @Nullable private final AccountAuditRecorder audit;
    @Nullable private final ObjectStorage objectStorage;
    @Nullable private final ObjectKeyPolicy keyPolicy;
    @Nullable private final TransactionTemplate tx;

    public CurrentAccountServiceImpl(UserAccountRepository userRepository,
                                     MedicalStaffRepository medicalStaffRepository,
                                     PatientRepository patientRepository) {
        this(userRepository, medicalStaffRepository, patientRepository, null, null, null, null, null);
    }

    @Autowired
    public CurrentAccountServiceImpl(UserAccountRepository userRepository,
                                     MedicalStaffRepository medicalStaffRepository,
                                     PatientRepository patientRepository,
                                     @Nullable PiiProtector protector,
                                     @Nullable AccountAuditRecorder audit,
                                     @Nullable ObjectStorage objectStorage,
                                     @Nullable ObjectKeyPolicy keyPolicy,
                                     @Nullable PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.patientRepository = patientRepository;
        this.protector = protector;
        this.audit = audit;
        this.objectStorage = objectStorage;
        this.keyPolicy = keyPolicy;
        this.tx = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
    }

    @Override
    @Transactional(readOnly = true)
    public CurrentAccountResponse describe(String userId) {
        UserAccount user = requireActiveUser(userId);
        boolean isPatient = Role.PATIENT.is(user.getRole());
        Optional<Patient> patient = isPatient ? patientRepository.findByUser_UserId(userId) : Optional.empty();
        String fullName = isPatient
                ? patient.map(Patient::getFullName).orElse(null)
                : medicalStaffRepository.findFullNameByAccountId(userId).orElse(null);
        List<DepartmentInfo> departments = isPatient ? List.of() : departmentsOf(userId);
        String avatarUrl = resolveAvatarUrl(user, patient.orElse(null));
        return new CurrentAccountResponse(user.getUsername(), fullName, user.getRole(), departments,
                Boolean.TRUE.equals(user.getMfaEnrolled()), avatarUrl);
    }

    @Override
    @Transactional(readOnly = true)
    public OwnAccountProfileResponse profile(String userId) {
        UserAccount user = requireActiveUser(userId);
        return buildOwnProfile(user);
    }

    @Override
    @Transactional
    public OwnAccountProfileResponse updateProfile(String userId, UpdateOwnStaffProfileRequest request) {
        if (request == null || request.isEmpty()) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Vui lòng nhập ít nhất một thông tin cần cập nhật");
        }
        UserAccount user = requireActiveUser(userId);
        MedicalStaff staff = medicalStaffRepository.findByAccount_UserId(userId)
                .orElseThrow(() -> new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Tài khoản này chưa gắn hồ sơ nhân viên để chỉnh sửa thông tin liên hệ"));

        List<String> changedFields = new ArrayList<>();

        if (request.phoneNumber() != null) {
            if (protector == null) {
                throw new AppException(SystemErrorCode.INTERNAL_ERROR, "Dịch vụ bảo vệ dữ liệu không khả dụng");
            }
            String phone = request.phoneNumber().replaceAll("\\s+", "");
            if (!phone.matches("^0\\d{9}$")) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Số điện thoại phải gồm đúng 10 chữ số bắt đầu bằng 0");
            }
            ProtectedPii encrypted = protector.protect(PiiField.PHONE_NUMBER, phone);
            if (!encrypted.hash().equals(staff.getPhoneNumberHash())) {
                Optional<MedicalStaff> owner = medicalStaffRepository.findByPhoneNumberHash(encrypted.hash());
                if (owner.isPresent() && !owner.get().getStaffId().equals(staff.getStaffId())) {
                    throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                            "Số điện thoại này đã được sử dụng bởi nhân viên khác");
                }
                staff.setPhoneNumber(encrypted.ciphertext());
                staff.setPhoneNumberHash(encrypted.hash());
                changedFields.add("phoneNumber");
            }
        }

        if (request.address() != null) {
            String address = request.address().strip();
            if (address.isEmpty()) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Địa chỉ liên hệ không được để trống");
            }
            if (address.length() > 255) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Địa chỉ không được vượt quá 255 ký tự");
            }
            if (!address.equals(staff.getAddress())) {
                staff.setAddress(address);
                changedFields.add("address");
            }
        }

        if (changedFields.isEmpty()) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Bạn chưa thay đổi thông tin nào");
        }

        staff.setUpdatedAt(Instant.now());
        medicalStaffRepository.save(staff);

        if (audit != null) {
            audit.record(userId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_STAFF_ACCOUNT, staff.getStaffId(),
                    AuditJson.object()
                            .put("selfService", "true")
                            .put("fields", changedFields)
                            .build());
        }

        return buildOwnProfile(user, staff);
    }

    @Override
    public AvatarUploadInitResponse initAvatarUpload(String userId, AvatarUploadInitRequest request) {
        requireStorage();
        inTx(() -> requireActiveUser(userId));

        String contentType = request == null || request.contentType() == null
                ? "" : request.contentType().strip().toLowerCase(Locale.ROOT);
        String ext = ALLOWED_AVATAR_TYPES.get(contentType);
        if (ext == null) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Ảnh đại diện chỉ hỗ trợ định dạng JPEG, PNG hoặc WebP");
        }
        if (request.sizeBytes() < 1 || request.sizeBytes() > MAX_AVATAR_BYTES) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Kích thước ảnh đại diện tối đa 5 MB");
        }

        String key = keyPolicy.newKey(AVATAR_AREA, userId, ext);
        String uploadUrl = objectStorage.presignSingleUpload(key, contentType, request.sizeBytes());
        return new AvatarUploadInitResponse(key, uploadUrl, contentType, MAX_AVATAR_BYTES);
    }

    @Override
    public OwnAccountProfileResponse confirmAvatarUpload(String userId, String objectKey) {
        requireStorage();
        inTx(() -> requireActiveUser(userId));
        String normalizedKey = objectKey == null ? "" : objectKey.strip();
        if (!keyPolicy.owns(normalizedKey, AVATAR_AREA, userId)) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Khóa ảnh đại diện không hợp lệ");
        }

        StoredObject stored = objectStorage.stat(normalizedKey)
                .orElseThrow(() -> new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Không tìm thấy tệp ảnh vừa tải lên. Vui lòng thử lại"));
        String contentType = stored.contentType() == null
                ? "" : stored.contentType().strip().toLowerCase(Locale.ROOT);
        byte[] head = objectStorage.readHead(normalizedKey, 12);
        if (!ALLOWED_AVATAR_TYPES.containsKey(contentType) || stored.sizeBytes() < 1
                || stored.sizeBytes() > MAX_AVATAR_BYTES || !matchesImageSignature(contentType, head)) {
            safeDelete(normalizedKey);
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Tệp ảnh đại diện không đúng định dạng ảnh hoặc vượt quá 5 MB");
        }

        String[] oldKeys = new String[2];
        OwnAccountProfileResponse response = inTx(() -> {
            UserAccount user = requireActiveUser(userId);
            oldKeys[0] = user.getAvatarKey();
            user.setAvatarKey(normalizedKey);
            user.setAvatarContentType(contentType);
            userRepository.save(user);

            if (Role.PATIENT.is(user.getRole())) {
                patientRepository.findByUser_UserId(userId).ifPresent(patient -> {
                    oldKeys[1] = patient.getAvatarKey();
                    patient.setAvatarKey(normalizedKey);
                    patient.setAvatarContentType(contentType);
                    patient.setUpdatedAt(Instant.now());
                    patientRepository.save(patient);
                });
            }

            if (audit != null) {
                String entity = Role.PATIENT.is(user.getRole())
                        ? AuditConstants.ENTITY_PATIENT_PORTAL
                        : AuditConstants.ENTITY_STAFF_ACCOUNT;
                audit.record(userId, AuditConstants.ACTION_UPDATE, entity, userId,
                        AuditJson.object()
                                .put("selfService", "true")
                                .put("card", "avatar")
                                .put("contentType", contentType)
                                .build());
            }
            return buildOwnProfile(user);
        });

        for (String previousKey : oldKeys) {
            if (previousKey != null && !previousKey.isBlank() && !previousKey.equals(normalizedKey)) {
                safeDelete(previousKey);
            }
        }
        return response;
    }

    private UserAccount requireActiveUser(String userId) {
        UserAccount user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(SystemErrorCode.UNAUTHORIZED));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        return user;
    }

    private List<DepartmentInfo> departmentsOf(String userId) {
        return medicalStaffRepository.findDepartmentsByAccountId(userId).stream()
                .map(row -> new DepartmentInfo(row.departmentCode(), row.departmentName()))
                .toList();
    }

    private OwnAccountProfileResponse buildOwnProfile(UserAccount user) {
        if (Role.PATIENT.is(user.getRole())) {
            Patient patient = patientRepository.findByUser_UserId(user.getUserId()).orElse(null);
            return new OwnAccountProfileResponse(
                    user.getUserId(),
                    user.getUsername(),
                    user.getRole(),
                    null,
                    patient != null ? patient.getFullName() : null,
                    patient != null ? patient.getDateOfBirth() : null,
                    patient != null ? patient.getGender() : null,
                    patient != null && protector != null ? protector.maskedView(PiiField.CITIZEN_ID, patient.getCitizenId()) : null,
                    patient != null && protector != null ? protector.maskedView(PiiField.PHONE_NUMBER, patient.getPhoneNumber()) : null,
                    patient != null ? patient.getAddress() : null,
                    List.of(),
                    resolveAvatarUrl(user, patient),
                    false,
                    Boolean.TRUE.equals(user.getMfaEnrolled())
            );
        }
        MedicalStaff staff = medicalStaffRepository.findByAccount_UserId(user.getUserId()).orElse(null);
        return buildOwnProfile(user, staff);
    }

    private OwnAccountProfileResponse buildOwnProfile(UserAccount user, @Nullable MedicalStaff staff) {
        List<DepartmentInfo> departments = departmentsOf(user.getUserId());
        String citizenMasked = staff != null && protector != null
                ? protector.maskedView(PiiField.CITIZEN_ID, staff.getCitizenId()) : null;
        String phoneMasked = staff != null && protector != null
                ? protector.maskedView(PiiField.PHONE_NUMBER, staff.getPhoneNumber()) : null;
        return new OwnAccountProfileResponse(
                user.getUserId(),
                user.getUsername(),
                user.getRole(),
                staff != null ? staff.getStaffId() : null,
                staff != null ? staff.getFullName() : null,
                staff != null ? staff.getDateOfBirth() : null,
                staff != null ? staff.getGender() : null,
                citizenMasked,
                phoneMasked,
                staff != null ? staff.getAddress() : null,
                departments,
                resolveAvatarUrl(user, null),
                staff != null,
                Boolean.TRUE.equals(user.getMfaEnrolled())
        );
    }

    private String resolveAvatarUrl(UserAccount user, @Nullable Patient patient) {
        if (objectStorage == null) {
            return null;
        }
        String key = user.getAvatarKey();
        String contentType = user.getAvatarContentType();
        if ((key == null || key.isBlank()) && patient != null) {
            key = patient.getAvatarKey();
            contentType = patient.getAvatarContentType();
        }
        if (key == null || key.isBlank()) {
            return null;
        }
        String resolvedType = contentType == null || contentType.isBlank() ? "image/jpeg" : contentType;
        try {
            return objectStorage.presignDownload(key, "avatar", resolvedType);
        } catch (AppException e) {
            log.warn("Could not presign avatar URL for user {}: {}", user.getUserId(), e.getCode());
            return null;
        }
    }

    private void requireStorage() {
        if (objectStorage == null || keyPolicy == null) {
            throw new AppException(SystemErrorCode.STORAGE_UNAVAILABLE);
        }
    }

    private void safeDelete(String key) {
        try {
            objectStorage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Best-effort cleanup of avatar key failed: {}", e.getClass().getSimpleName());
        }
    }

    private <T> T inTx(Supplier<T> work) {
        return tx != null ? tx.execute(status -> work.get()) : work.get();
    }

    private static boolean matchesImageSignature(String contentType, byte[] head) {
        if (head == null) {
            return true;
        }
        return switch (contentType) {
            case "image/jpeg" -> head.length >= 3
                    && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF;
            case "image/png" -> head.length >= 8
                    && (head[0] & 0xFF) == 0x89 && head[1] == 0x50 && head[2] == 0x4E && head[3] == 0x47
                    && head[4] == 0x0D && head[5] == 0x0A && head[6] == 0x1A && head[7] == 0x0A;
            case "image/webp" -> head.length >= 12
                    && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                    && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P';
            default -> false;
        };
    }
}
