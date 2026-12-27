package com.hpms.service.patient.impl;

import com.hpms.config.StorageProperties;
import com.hpms.dto.request.patient.AvatarUploadInitRequest;
import com.hpms.dto.request.patient.UpdateOwnProfileRequest;
import com.hpms.dto.response.patient.AvatarUploadInitResponse;
import com.hpms.dto.response.patient.OwnUnmaskResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.MedicalHistoryRepository;
import com.hpms.repository.patient.MedicalHistoryRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.service.storage.ObjectKeyPolicy;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.service.storage.StoredObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientPortalServiceImplTest {

    private static final String CITIZEN_ID = "079085012345";
    private static final String PHONE = "0902123567";
    private static final String EMERGENCY_PHONE = "0912123789";
    private static final String INSURANCE = "DN4797912345678";

    @Mock private PatientRepository patientRepository;
    @Mock private HealthRecordRepository healthRecordRepository;
    @Mock private DrugAllergyHistoryRepository allergyRepository;
    @Mock private MedicalHistoryRepository historyRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private ObjectStorage objectStorage;

    private PiiProtector protector;
    private PatientPortalServiceImpl service;
    private Patient patient;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) 5);
        protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
        patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An")
                .dateOfBirth(LocalDate.of(1985, 8, 15)).gender("MALE")
                .address("12 Nguyễn Trãi, Quận 1, TP. Hồ Chí Minh")
                .citizenId(protector.protect(PiiField.CITIZEN_ID, CITIZEN_ID).ciphertext())
                .phoneNumber(protector.protect(PiiField.PHONE_NUMBER, PHONE).ciphertext())
                .emergencyContactName("Nguyễn Thị Lan (Vợ)")
                .emergencyContactPhone(protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, EMERGENCY_PHONE).ciphertext())
                .healthInsuranceNumber(protector.protect(PiiField.HEALTH_INSURANCE_NUMBER, INSURANCE).ciphertext())
                .registrationDate(LocalDate.of(2026, 11, 12)).build();
        when(patientRepository.findByUser_UserId("usr_patient")).thenReturn(Optional.of(patient));
        when(healthRecordRepository.findByPatient_PatientId("BN-26-0001"))
                .thenReturn(Optional.of(HealthRecord.builder().recordId("HSSK-26-0001").patient(patient).build()));
        when(allergyRepository.findActiveByPatientId("BN-26-0001")).thenReturn(List.of(
                new DrugAllergyRow("DU-1", "Penicillin", "ANAPHYLAXIS", "Sốc phản vệ", LocalDate.of(2024, 3, 2)),
                new DrugAllergyRow("DU-1", "Aspirin", "MILD", "Phát ban nhẹ", LocalDate.of(2025, 6, 11))));
        when(historyRepository.findRowsByRecordId("HSSK-26-0001")).thenReturn(List.of(
                new MedicalHistoryRow("TS-1", "I10", "Bệnh tăng huyết áp vô căn (nguyên phát)", LocalDate.of(2025, 9, 28),
                        null, "ONGOING", true)));
        ObjectKeyPolicy keyPolicy = new ObjectKeyPolicy(
                new StorageProperties("fake", "test-bucket", "ap-southeast-2", "dev", Duration.ofMinutes(10)));
        service = new PatientPortalServiceImpl(new PortalPatientResolver(patientRepository, audit),
                healthRecordRepository, allergyRepository, historyRepository, protector, audit,
                patientRepository, objectStorage, keyPolicy);
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("The profile has the identity, the contact, the insurance and the allergies of the account's patient")
    void ownProfile() {
        PatientProfileResponse profile = service.profile("usr_patient", null);

        assertThat(profile.patientCode()).isEqualTo("BN-26-0001");
        assertThat(profile.healthRecordId()).isEqualTo("HSSK-26-0001");
        assertThat(profile.fullName()).isEqualTo("Nguyễn Văn An");
        assertThat(profile.dateOfBirth()).isEqualTo(LocalDate.of(1985, 8, 15));
        assertThat(profile.gender()).isEqualTo("MALE");
        assertThat(profile.address()).isEqualTo("12 Nguyễn Trãi, Quận 1, TP. Hồ Chí Minh");
        assertThat(profile.emergencyContact().name()).isEqualTo("Nguyễn Thị Lan (Vợ)");
        assertThat(profile.registrationDate()).isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(profile.allergies()).extracting(PatientProfileResponse.Allergy::activeIngredient)
                .containsExactly("Penicillin", "Aspirin");
        assertThat(profile.allergies().get(0).manifestation()).isEqualTo("Sốc phản vệ");
        assertThat(profile.allergies().get(0).severity()).isEqualTo("ANAPHYLAXIS");
    }

    @Test
    @DisplayName("The whole medical history of the record is shown, with the status and the chronic flag")
    void medicalHistory() {
        when(historyRepository.findRowsByRecordId("HSSK-26-0001")).thenReturn(List.of(
                new MedicalHistoryRow("TS-1", "I10", "Bệnh tăng huyết áp vô căn (nguyên phát)",
                        LocalDate.of(2025, 9, 28), "Ghi chú của bác sĩ", "ONGOING", true),
                new MedicalHistoryRow("TS-2", null, "Mổ ruột thừa", LocalDate.of(2019, 7, 9), null, "PAST", false)));

        PatientProfileResponse profile = service.profile("usr_patient", null);

        assertThat(profile.medicalHistory()).containsExactly(
                new PatientProfileResponse.MedicalHistoryItem("I10", "Bệnh tăng huyết áp vô căn (nguyên phát)",
                        LocalDate.of(2025, 9, 28), "ONGOING", true),
                new PatientProfileResponse.MedicalHistoryItem(null, "Mổ ruột thừa", LocalDate.of(2019, 7, 9),
                        "PAST", false));
    }

    @Test
    @DisplayName("The citizen ID and the phone numbers are masked, the health insurance number is shown as it is")
    void maskingAndInsurance() {
        PatientProfileResponse profile = service.profile("usr_patient", null);

        assertThat(profile.citizenIdMasked()).isEqualTo("079xxxxxx345");
        assertThat(profile.phoneNumberMasked()).isEqualTo("090xxxx567");
        assertThat(profile.emergencyContact().phoneMasked()).isEqualTo("091xxxx789");
        assertThat(profile.healthInsuranceNumber()).isEqualTo(INSURANCE);
    }

    @Test
    @DisplayName("Values that were never recorded are null, and a patient without allergies has an empty list")
    void optionalValues() {
        patient.setCitizenId(null);
        patient.setHealthInsuranceNumber(null);
        patient.setAddress(null);
        when(allergyRepository.findActiveByPatientId("BN-26-0001")).thenReturn(List.of());
        when(historyRepository.findRowsByRecordId("HSSK-26-0001")).thenReturn(List.of());
        when(healthRecordRepository.findByPatient_PatientId("BN-26-0001")).thenReturn(Optional.empty());

        PatientProfileResponse profile = service.profile("usr_patient", null);

        assertThat(profile.citizenIdMasked()).isNull();
        assertThat(profile.healthInsuranceNumber()).isNull();
        assertThat(profile.address()).isNull();
        assertThat(profile.healthRecordId()).isNull();
        assertThat(profile.allergies()).isEmpty();
        assertThat(profile.medicalHistory()).isEmpty();
    }

    @Test
    @DisplayName("Asking for one's own patient code is allowed, also with spaces around it or empty")
    void askingForOneSelf() {
        assertThat(service.profile("usr_patient", "BN-26-0001").patientCode()).isEqualTo("BN-26-0001");
        assertThat(service.profile("usr_patient", "  BN-26-0001 ").patientCode()).isEqualTo("BN-26-0001");
        assertThat(service.profile("usr_patient", "").patientCode()).isEqualTo("BN-26-0001");
    }

    @Test
    @DisplayName("Asking for another patient is PAT_013, audited as a refusal, and nothing is read")
    void anotherPatientIsRefused() {
        assertRefusedWith(() -> service.profile("usr_patient", "BN-26-0002"), "PAT_013");

        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0002"), anyString());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
        verifyNoInteractions(allergyRepository, healthRecordRepository);
    }

    @Test
    @DisplayName("The patient code a client sent is cut to the length the audit column holds")
    void aLongPatientCodeIsCutForTheAudit() {
        assertRefusedWith(() -> service.profile("usr_patient", "X".repeat(200)), "PAT_013");

        ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), target.capture(), anyString());
        assertThat(target.getValue()).hasSize(50);
    }

    @Test
    @DisplayName("An account that belongs to no patient is PAT_014 and the refusal is audited")
    void accountNotLinked() {
        when(patientRepository.findByUser_UserId("usr_orphan")).thenReturn(Optional.empty());

        assertRefusedWith(() -> service.profile("usr_orphan", null), "PAT_014");

        verify(audit).recordRefusal(eq("usr_orphan"), eq("VIEW"), eq("patient.portal"), eq(null), anyString());
    }

    @Test
    @DisplayName("Each view is audited with the card and the number of allergies, and never with the personal data")
    void theViewIsAudited() {
        service.profile("usr_patient", null);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains("profile", "allergyCount");
        assertThat(diff.getValue()).doesNotContain(CITIZEN_ID, PHONE, INSURANCE, "Nguyễn Văn An", "Penicillin");
    }

    @Test
    @DisplayName("An insurance number that cannot be decrypted is PAT_008 and is never shown as stored")
    void undecryptableInsurance() {
        patient.setHealthInsuranceNumber("not-a-ciphertext");

        assertRefusedWith(() -> service.profile("usr_patient", null), "PAT_008");

        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    // ---------------- showing the hidden values ----------------

    @Test
    @DisplayName("The citizen ID and the phone number are revealed in full in one call")
    void unmaskTwoValues() {
        OwnUnmaskResponse response = service.unmask("usr_patient", null,
                List.of(PiiField.CITIZEN_ID, PiiField.PHONE_NUMBER));

        assertThat(response.values()).containsEntry(PiiField.CITIZEN_ID, CITIZEN_ID)
                .containsEntry(PiiField.PHONE_NUMBER, PHONE).hasSize(2);
    }

    @Test
    @DisplayName("The phone number of the emergency contact can be revealed too, and a repeated attribute counts once")
    void unmaskEmergencyPhone() {
        OwnUnmaskResponse response = service.unmask("usr_patient", null,
                List.of(PiiField.EMERGENCY_CONTACT_PHONE, PiiField.EMERGENCY_CONTACT_PHONE));

        assertThat(response.values()).containsOnlyKeys(PiiField.EMERGENCY_CONTACT_PHONE)
                .containsEntry(PiiField.EMERGENCY_CONTACT_PHONE, EMERGENCY_PHONE);
    }

    @Test
    @DisplayName("A value the patient never gave is returned as null, not as an error")
    void unmaskAMissingValue() {
        patient.setCitizenId(null);

        OwnUnmaskResponse response = service.unmask("usr_patient", null,
                List.of(PiiField.CITIZEN_ID, PiiField.PHONE_NUMBER));

        assertThat(response.values()).containsEntry(PiiField.CITIZEN_ID, null).containsEntry(PiiField.PHONE_NUMBER, PHONE);
    }

    @Test
    @DisplayName("Only attributes the profile shows masked can be asked for: the insurance number is refused")
    void unmaskANotMaskedAttribute() {
        assertRefusedWith(() -> service.unmask("usr_patient", null, List.of(PiiField.HEALTH_INSURANCE_NUMBER)),
                "SYS_006");

        verifyNoInteractions(patientRepository, audit);
    }

    @Test
    @DisplayName("Revealing is audited as an ordinary read with the names of the attributes, never their values")
    void unmaskIsAuditedAsAReadWithoutTheValues() {
        service.unmask("usr_patient", null, List.of(PiiField.CITIZEN_ID, PiiField.PHONE_NUMBER));

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0001"), diff.capture());
        verify(audit, never()).record(anyString(), eq("UNMASK"), anyString(), anyString(), anyString());
        assertThat(diff.getValue()).contains("unmask", "CITIZEN_ID", "PHONE_NUMBER");
        assertThat(diff.getValue()).doesNotContain(CITIZEN_ID, PHONE);
    }

    @Test
    @DisplayName("Revealing the values of another patient is PAT_013, audited as a refusal, and nothing is decrypted")
    void unmaskAnotherPatient() {
        assertRefusedWith(() -> service.unmask("usr_patient", "BN-26-0002", List.of(PiiField.CITIZEN_ID)), "PAT_013");

        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0002"), anyString());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("An account that belongs to no patient cannot reveal anything: PAT_014")
    void unmaskWithoutAPatient() {
        when(patientRepository.findByUser_UserId("usr_orphan")).thenReturn(Optional.empty());

        assertRefusedWith(() -> service.unmask("usr_orphan", null, List.of(PiiField.PHONE_NUMBER)), "PAT_014");
    }

    @Test
    @DisplayName("A value that cannot be decrypted is PAT_008 and nothing is audited as revealed")
    void unmaskAnUndecryptableValue() {
        patient.setPhoneNumber("not-a-ciphertext");

        assertRefusedWith(() -> service.unmask("usr_patient", null, List.of(PiiField.PHONE_NUMBER)), "PAT_008");

        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Self-service update encrypts phone numbers, updates address & emergency contact, and audits without PII")
    void updateProfileContactFields() {
        PatientProfileResponse updated = service.updateProfile("usr_patient", null,
                new UpdateOwnProfileRequest("0987 654 321", "  99 Lê Lợi, Q.1  ", "Trần Thị Mai", "0912345678"));

        assertThat(updated.address()).isEqualTo("99 Lê Lợi, Q.1");
        assertThat(updated.phoneNumberMasked()).isEqualTo("098xxxx321");
        assertThat(updated.emergencyContact().name()).isEqualTo("Trần Thị Mai");
        assertThat(updated.emergencyContact().phoneMasked()).isEqualTo("091xxxx678");
        assertThat(protector.reveal(patient.getPhoneNumber())).isEqualTo("0987654321");
        assertThat(patient.getPhoneNumberHash()).isEqualTo(protector.searchHash(PiiField.PHONE_NUMBER, "0987654321"));

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("UPDATE"), eq("patient.portal"), eq("BN-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains("phoneNumber", "address", "emergencyContactName")
                .doesNotContain("0987654321", "99 Lê Lợi", "Trần Thị Mai");
    }

    @Test
    @DisplayName("Avatar upload validates type/size, confirms ownership via S3 stat, deletes previous key, and returns presigned URL")
    void avatarUploadAndConfirm() {
        patient.setAvatarKey("dev/patient-avatars/BN-26-0001/00000000-0000-0000-0000-000000000001.jpg");
        when(objectStorage.presignSingleUpload(anyString(), eq("image/png"), eq(1024L)))
                .thenReturn("https://s3.example/put");
        AvatarUploadInitResponse init = service.initAvatarUpload("usr_patient", null,
                new AvatarUploadInitRequest("image/png", 1024L));

        assertThat(init.objectKey()).startsWith("dev/patient-avatars/BN-26-0001/").endsWith(".png");
        assertThat(init.uploadUrl()).isEqualTo("https://s3.example/put");

        when(objectStorage.stat(init.objectKey())).thenReturn(Optional.of(new StoredObject(1024L, "image/png")));
        when(objectStorage.presignDownload(init.objectKey(), "avatar", "image/png"))
                .thenReturn("https://s3.example/get-avatar");

        PatientProfileResponse updated = service.confirmAvatarUpload("usr_patient", null, init.objectKey());

        assertThat(updated.avatarUrl()).isEqualTo("https://s3.example/get-avatar");
        assertThat(patient.getAvatarKey()).isEqualTo(init.objectKey());
        verify(objectStorage).delete("dev/patient-avatars/BN-26-0001/00000000-0000-0000-0000-000000000001.jpg");
        assertRefusedWith(() -> service.initAvatarUpload("usr_patient", null,
                new AvatarUploadInitRequest("application/pdf", 1024L)), "SYS_006");
    }

    @Test
    @DisplayName("Patient profile exposes read-only bloodType and rhFactor from the lifetime health record")
    void profileIncludesBloodTypeAndRhFactor() {
        when(healthRecordRepository.findByPatient_PatientId("BN-26-0001"))
                .thenReturn(Optional.of(HealthRecord.builder()
                        .recordId("HSSK-26-0001")
                        .patient(patient)
                        .bloodType("O")
                        .rhFactor("Rh+")
                        .build()));

        PatientProfileResponse profile = service.profile("usr_patient", null);

        assertThat(profile.bloodType()).isEqualTo("O");
        assertThat(profile.rhFactor()).isEqualTo("Rh+");
    }
}
