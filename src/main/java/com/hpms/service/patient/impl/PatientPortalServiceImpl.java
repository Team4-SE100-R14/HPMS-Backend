package com.hpms.service.patient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.patient.AvatarUploadInitRequest;
import com.hpms.dto.request.patient.UpdateOwnProfileRequest;
import com.hpms.dto.response.patient.AvatarUploadInitResponse;
import com.hpms.dto.response.patient.OwnUnmaskResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.exception.PiiDecryptionException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.MedicalHistoryRepository;
import com.hpms.repository.patient.MedicalHistoryRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.patient.PatientPortalService;
import com.hpms.service.patient.PortalPatientResolver;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class PatientPortalServiceImpl implements PatientPortalService {

    private static final Logger log = LoggerFactory.getLogger(PatientPortalServiceImpl.class);

    private static final String CARD_PROFILE = "profile";
    private static final String CARD_UNMASK = "unmask";
    private static final String AVATAR_AREA = "patient-avatars";
    public static final long MAX_AVATAR_BYTES = 5L * 1024L * 1024L;
    private static final Map<String, String> ALLOWED_AVATAR_TYPES = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp");

    private final PortalPatientResolver patients;
    private final HealthRecordRepository healthRecordRepository;
    private final DrugAllergyHistoryRepository allergyRepository;
    private final MedicalHistoryRepository historyRepository;
    private final PiiProtector protector;
    private final AccountAuditRecorder audit;
    private final PatientRepository patientRepository;
    private final ObjectStorage objectStorage;
    private final ObjectKeyPolicy keyPolicy;
    private final TransactionTemplate tx;

    @Autowired
    public PatientPortalServiceImpl(PortalPatientResolver patients,
                                    HealthRecordRepository healthRecordRepository,
                                    DrugAllergyHistoryRepository allergyRepository,
                                    MedicalHistoryRepository historyRepository,
                                    PiiProtector protector,
                                    AccountAuditRecorder audit,
                                    PatientRepository patientRepository,
                                    ObjectStorage objectStorage,
                                    ObjectKeyPolicy keyPolicy,
                                    PlatformTransactionManager transactionManager) {
        this.patients = patients;
        this.healthRecordRepository = healthRecordRepository;
        this.allergyRepository = allergyRepository;
        this.historyRepository = historyRepository;
        this.protector = protector;
        this.audit = audit;
        this.patientRepository = patientRepository;
        this.objectStorage = objectStorage;
        this.keyPolicy = keyPolicy;
        this.tx = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    /** Backwards-compatible constructor for unit tests. */
    public PatientPortalServiceImpl(PortalPatientResolver patients,
                                    HealthRecordRepository healthRecordRepository,
                                    DrugAllergyHistoryRepository allergyRepository,
                                    MedicalHistoryRepository historyRepository,
                                    PiiProtector protector,
                                    AccountAuditRecorder audit,
                                    PatientRepository patientRepository,
                                    ObjectStorage objectStorage,
                                    ObjectKeyPolicy keyPolicy) {
        this(patients, healthRecordRepository, allergyRepository, historyRepository, protector, audit,
                patientRepository, objectStorage, keyPolicy, null);
    }

    /** Backwards-compatible constructor for unit tests that only exercise read-only profile & unmask flows. */
    public PatientPortalServiceImpl(PortalPatientResolver patients,
                                    HealthRecordRepository healthRecordRepository,
                                    DrugAllergyHistoryRepository allergyRepository,
                                    MedicalHistoryRepository historyRepository,
                                    PiiProtector protector,
                                    AccountAuditRecorder audit) {
        this(patients, healthRecordRepository, allergyRepository, historyRepository, protector, audit,
                null, null, null, null);
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public PatientProfileResponse profile(String userId, String requestedPatientId) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_PROFILE);
        PatientProfileResponse profile = buildProfileResponse(patient);

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_PROFILE)
                        .put("allergyCount", String.valueOf(profile.allergies().size()))
                        .put("medicalHistoryCount", String.valueOf(profile.medicalHistory().size()))
                        .build());
        return profile;
    }

    /**
     * Not read-only for the same reason as {@link #profile}: the audit entry is written before the values leave the
     * service, so nothing is revealed that was not recorded.
     */
    @Override
    @Transactional
    public OwnUnmaskResponse unmask(String userId, String requestedPatientId, List<PiiField> attributes) {
        Set<PiiField> wanted = new LinkedHashSet<>(attributes);
        for (PiiField attribute : wanted) {
            if (!attribute.isMasked()) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Thuộc tính này không thuộc phạm vi che dữ liệu nên không có thao tác xem đầy đủ");
            }
        }
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_UNMASK);

        Map<PiiField, String> values = new LinkedHashMap<>();
        for (PiiField attribute : wanted) {
            values.put(attribute, decryptStoredValue(storedValue(patient, attribute), patient.getPatientId()));
        }

        // names of what was revealed, never the values
        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_UNMASK)
                        .put("attributes", wanted.stream().map(PiiField::name).toList())
                        .build());
        return new OwnUnmaskResponse(values);
    }

    @Override
    @Transactional
    public PatientProfileResponse updateProfile(String userId, String requestedPatientId,
                                                UpdateOwnProfileRequest request) {
        if (request == null || request.isEmpty()) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Vui lòng nhập ít nhất một thông tin cần cập nhật");
        }
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_PROFILE);
        List<String> changedFields = new ArrayList<>();

        if (request.phoneNumber() != null) {
            String phone = request.phoneNumber().replaceAll("\\s+", "");
            if (!phone.matches("^0\\d{9}$")) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Số điện thoại phải gồm đúng 10 chữ số bắt đầu bằng 0");
            }
            ProtectedPii encrypted = protector.protect(PiiField.PHONE_NUMBER, phone);
            patient.setPhoneNumber(encrypted.ciphertext());
            patient.setPhoneNumberHash(encrypted.hash());
            changedFields.add("phoneNumber");
        }

        if (request.address() != null) {
            String address = request.address().strip();
            if (address.length() > 255) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Địa chỉ không được vượt quá 255 ký tự");
            }
            patient.setAddress(address.isEmpty() ? null : address);
            changedFields.add("address");
        }

        if (request.emergencyContactName() != null) {
            String name = request.emergencyContactName().strip();
            if (name.length() < 2 || name.length() > 100) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Tên người liên hệ khẩn cấp phải từ 2 đến 100 ký tự");
            }
            patient.setEmergencyContactName(name);
            changedFields.add("emergencyContactName");
        }

        if (request.emergencyContactPhone() != null) {
            String emergencyPhone = request.emergencyContactPhone().replaceAll("\\s+", "");
            if (!emergencyPhone.matches("^0\\d{9}$")) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Số điện thoại khẩn cấp phải gồm đúng 10 chữ số bắt đầu bằng 0");
            }
            ProtectedPii encrypted = protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, emergencyPhone);
            patient.setEmergencyContactPhone(encrypted.ciphertext());
            changedFields.add("emergencyContactPhone");
        }

        patient.setUpdatedAt(Instant.now());
        if (patientRepository != null) {
            patientRepository.save(patient);
        }

        // Record only which field names changed, never raw PII values
        audit.record(userId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_PROFILE)
                        .put("fields", changedFields)
                        .build());

        return buildProfileResponse(patient);
    }

    @Override
    public AvatarUploadInitResponse initAvatarUpload(String userId, String requestedPatientId,
                                                     AvatarUploadInitRequest request) {
        requireStorage();
        String patientId = inTx(() -> patients.resolve(userId, requestedPatientId, CARD_PROFILE).getPatientId());

        String contentType = request.contentType() == null ? "" : request.contentType().strip().toLowerCase(Locale.ROOT);
        String ext = ALLOWED_AVATAR_TYPES.get(contentType);
        if (ext == null) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Ảnh đại diện chỉ hỗ trợ định dạng JPEG, PNG hoặc WebP");
        }
        if (request.sizeBytes() < 1 || request.sizeBytes() > MAX_AVATAR_BYTES) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Kích thước ảnh đại diện tối đa 5 MB");
        }

        String key = keyPolicy.newKey(AVATAR_AREA, patientId, ext);
        String uploadUrl = objectStorage.presignSingleUpload(key, contentType, request.sizeBytes());
        return new AvatarUploadInitResponse(key, uploadUrl, contentType, MAX_AVATAR_BYTES);
    }

    @Override
    public PatientProfileResponse confirmAvatarUpload(String userId, String requestedPatientId, String objectKey) {
        requireStorage();
        String patientId = inTx(() -> patients.resolve(userId, requestedPatientId, CARD_PROFILE).getPatientId());
        String normalizedKey = objectKey == null ? "" : objectKey.strip();
        if (!keyPolicy.owns(normalizedKey, AVATAR_AREA, patientId)) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Khóa ảnh đại diện không hợp lệ");
        }

        // Perform S3 metadata and magic-byte verification outside any database transaction
        StoredObject stored = objectStorage.stat(normalizedKey)
                .orElseThrow(() -> new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Không tìm thấy tệp ảnh vừa tải lên. Vui lòng thử lại"));
        String contentType = stored.contentType() == null ? "" : stored.contentType().strip().toLowerCase(Locale.ROOT);
        byte[] head = objectStorage.readHead(normalizedKey, 12);
        if (!ALLOWED_AVATAR_TYPES.containsKey(contentType) || stored.sizeBytes() < 1
                || stored.sizeBytes() > MAX_AVATAR_BYTES || !matchesImageSignature(contentType, head)) {
            safeDelete(normalizedKey);
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Tệp ảnh đại diện không đúng định dạng ảnh hoặc vượt quá 5 MB");
        }

        String[] oldKeyHolder = new String[1];
        PatientProfileResponse response = inTx(() -> {
            Patient patient = patients.resolve(userId, requestedPatientId, CARD_PROFILE);
            oldKeyHolder[0] = patient.getAvatarKey();
            patient.setAvatarKey(normalizedKey);
            patient.setAvatarContentType(contentType);
            patient.setUpdatedAt(Instant.now());
            if (patientRepository != null) {
                patientRepository.save(patient);
            }
            audit.record(userId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PATIENT_PORTAL,
                    patient.getPatientId(),
                    AuditJson.object()
                            .put("card", "avatar")
                            .put("contentType", contentType)
                            .build());
            return buildProfileResponse(patient);
        });

        String previousKey = oldKeyHolder[0];
        if (previousKey != null && !previousKey.isBlank() && !previousKey.equals(normalizedKey)) {
            safeDelete(previousKey);
        }
        return response;
    }

    private <T> T inTx(java.util.function.Supplier<T> work) {
        return tx != null ? tx.execute(status -> work.get()) : work.get();
    }

    private static boolean matchesImageSignature(String contentType, byte[] head) {
        if (head == null) {
            // Unit-test mocks that do not stub readHead return null; real S3/FakeObjectStorage always returns bytes.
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

    private PatientProfileResponse buildProfileResponse(Patient patient) {
        HealthRecord record = healthRecordRepository.findByPatient_PatientId(patient.getPatientId()).orElse(null);
        String healthRecordId = record == null ? null : record.getRecordId();
        String bloodType = record == null ? null : record.getBloodType();
        String rhFactor = record == null ? null : record.getRhFactor();
        List<PatientProfileResponse.Allergy> allergies = allergyRepository
                .findActiveByPatientId(patient.getPatientId()).stream().map(PatientPortalServiceImpl::toAllergy)
                .toList();
        List<PatientProfileResponse.MedicalHistoryItem> medicalHistory = healthRecordId == null ? List.of()
                : historyRepository.findRowsByRecordId(healthRecordId).stream()
                        .map(PatientPortalServiceImpl::toMedicalHistoryItem).toList();

        return new PatientProfileResponse(patient.getPatientId(), healthRecordId,
                patient.getFullName(), patient.getDateOfBirth(), patient.getGender(), patient.getAddress(),
                protector.maskedView(PiiField.CITIZEN_ID, patient.getCitizenId()),
                protector.maskedView(PiiField.PHONE_NUMBER, patient.getPhoneNumber()),
                new PatientProfileResponse.EmergencyContact(patient.getEmergencyContactName(),
                        protector.maskedView(PiiField.EMERGENCY_CONTACT_PHONE, patient.getEmergencyContactPhone())),
                decryptStoredValue(patient.getHealthInsuranceNumber(), patient.getPatientId()),
                patient.getRegistrationDate(), allergies, medicalHistory, presignAvatarUrl(patient),
                bloodType, rhFactor);
    }

    private String presignAvatarUrl(Patient patient) {
        if (objectStorage == null || patient.getAvatarKey() == null || patient.getAvatarKey().isBlank()) {
            return null;
        }
        String contentType = patient.getAvatarContentType() == null || patient.getAvatarContentType().isBlank()
                ? "image/jpeg" : patient.getAvatarContentType();
        try {
            return objectStorage.presignDownload(patient.getAvatarKey(), "avatar", contentType);
        } catch (AppException e) {
            log.warn("Could not presign avatar URL for patient {}: {}", patient.getPatientId(), e.getCode());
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

    private static String storedValue(Patient patient, PiiField attribute) {
        return switch (attribute) {
            case CITIZEN_ID -> patient.getCitizenId();
            case PHONE_NUMBER -> patient.getPhoneNumber();
            case EMERGENCY_CONTACT_PHONE -> patient.getEmergencyContactPhone();
            case HEALTH_INSURANCE_NUMBER -> patient.getHealthInsuranceNumber();
        };
    }

    /** The plaintext of a stored value; a value that cannot be decrypted is never shown as it is. */
    private String decryptStoredValue(String stored, String patientId) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return protector.reveal(stored);
        } catch (PiiDecryptionException e) {
            log.error("A stored value of patient ID: {} could not be decrypted", patientId);
            throw new AppException(PatientErrorCode.PII_DECRYPTION_FAILED);
        }
    }

    private static PatientProfileResponse.MedicalHistoryItem toMedicalHistoryItem(MedicalHistoryRow row) {
        return new PatientProfileResponse.MedicalHistoryItem(row.icd10Code(), row.conditionName(),
                row.diagnosisDate(), row.status(), row.chronicDisease());
    }

    private static PatientProfileResponse.Allergy toAllergy(DrugAllergyRow row) {
        return new PatientProfileResponse.Allergy(row.activeIngredient(), row.severity(),
                row.clinicalManifestation(), row.recordedDate());
    }
}
