package com.hpms.service.patient.impl;

import com.hpms.dto.response.patient.UnmaskResponse;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiAccessFailureReason;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.security.pii.PiiAccessAuditor;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientPiiServiceImplTest {

    private static final String CITIZEN_ID = "079095000123";
    private static final String PHONE = "0901234567";
    private static final String EMERGENCY_PHONE = "0907654321";

    @Mock private PatientRepository patientRepository;
    @Mock private MedicalStaffRepository staffRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private PiiAccessAuditor auditor;

    private PiiProtector protector;
    private PatientPiiServiceImpl service;
    private Patient patient;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 9);
        protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
        service = new PatientPiiServiceImpl(patientRepository, staffRepository, encounterRepository,
                inpatientRepository, protector, auditor);

        patient = Patient.builder().patientId("pat_1").fullName("Test Patient")
                .citizenId(protector.protect(PiiField.CITIZEN_ID, CITIZEN_ID).ciphertext())
                .phoneNumber(protector.protect(PiiField.PHONE_NUMBER, PHONE).ciphertext())
                .emergencyContactPhone(
                        protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, EMERGENCY_PHONE).ciphertext())
                .build();
        when(patientRepository.findById("pat_1")).thenReturn(Optional.of(patient));
        when(staffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.of("stf_doctor"));
    }

    private static void assertCode(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("A receptionist should see the full value and the success should be audited")
    void receptionistCanUnmask() {
        UnmaskResponse response = service.unmask("usr_rec", "RECEPTIONIST", "pat_1", PiiField.CITIZEN_ID);

        assertThat(response.value()).isEqualTo(CITIZEN_ID);
        assertThat(response.attribute()).isEqualTo(PiiField.CITIZEN_ID);
        assertThat(response.displaySeconds()).isEqualTo(30);
        verify(auditor).recordSuccess("usr_rec", "pat_1", PiiField.CITIZEN_ID);
        verifyNoInteractions(staffRepository, encounterRepository, inpatientRepository);
    }

    @ParameterizedTest
    @EnumSource(value = PiiField.class, names = {"CITIZEN_ID", "PHONE_NUMBER", "EMERGENCY_CONTACT_PHONE"})
    @DisplayName("Each masked attribute should return its own value")
    void returnsTheRequestedAttribute(PiiField attribute) {
        String expected = switch (attribute) {
            case CITIZEN_ID -> CITIZEN_ID;
            case PHONE_NUMBER -> PHONE;
            default -> EMERGENCY_PHONE;
        };

        assertThat(service.unmask("usr_rec", "RECEPTIONIST", "pat_1", attribute).value()).isEqualTo(expected);
    }

    @Test
    @DisplayName("A doctor examining the patient in an unlocked encounter should be allowed")
    void doctorWithOpenEncounterCanUnmask() {
        when(encounterRepository.existsOpenEncounter("pat_1", "stf_doctor")).thenReturn(true);

        assertThat(service.unmask("usr_doctor", "DOCTOR", "pat_1", PiiField.PHONE_NUMBER).value()).isEqualTo(PHONE);
        verify(auditor).recordSuccess("usr_doctor", "pat_1", PiiField.PHONE_NUMBER);
    }

    @Test
    @DisplayName("The attending doctor of an admission under treatment should be allowed")
    void attendingDoctorCanUnmask() {
        when(encounterRepository.existsOpenEncounter(anyString(), anyString())).thenReturn(false);
        when(inpatientRepository.existsByAttendingDoctorAndStatus("pat_1", "stf_doctor", "UNDER_TREATMENT"))
                .thenReturn(true);

        assertThat(service.unmask("usr_doctor", "DOCTOR", "pat_1", PiiField.CITIZEN_ID).value())
                .isEqualTo(CITIZEN_ID);
    }

    @Test
    @DisplayName("A doctor with no open encounter and no admission under treatment should be refused and audited")
    void doctorWithoutRelationshipIsRefused() {
        assertCode(() -> service.unmask("usr_doctor", "DOCTOR", "pat_1", PiiField.CITIZEN_ID), "PAT_006");

        verify(auditor).recordFailure("usr_doctor", "pat_1", PiiField.CITIZEN_ID, PiiAccessFailureReason.NOT_AUTHORIZED);
        verify(auditor, never()).recordSuccess(anyString(), anyString(), any());
        verifyNoInteractions(patientRepository);
    }

    @Test
    @DisplayName("A doctor account without a staff profile should be refused")
    void doctorWithoutStaffProfileIsRefused() {
        when(staffRepository.findStaffIdByAccountId("usr_orphan")).thenReturn(Optional.empty());

        assertCode(() -> service.unmask("usr_orphan", "DOCTOR", "pat_1", PiiField.CITIZEN_ID), "PAT_006");

        verifyNoInteractions(encounterRepository, inpatientRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NURSE", "ADMIN", "PARACLINICAL_TECHNICIAN", "PATIENT", "SOMETHING_ELSE", ""})
    @DisplayName("Roles other than receptionist and doctor should be refused and audited, without touching patient data")
    void otherRolesAreRefused(String role) {
        assertCode(() -> service.unmask("usr_x", role, "pat_1", PiiField.CITIZEN_ID), "PAT_006");

        verify(auditor).recordFailure("usr_x", "pat_1", PiiField.CITIZEN_ID, PiiAccessFailureReason.NOT_AUTHORIZED);
        verifyNoInteractions(patientRepository);
    }

    @Test
    @DisplayName("A token without a role should be refused")
    void missingRoleIsRefused() {
        assertCode(() -> service.unmask("usr_x", null, "pat_1", PiiField.CITIZEN_ID), "PAT_006");

        verify(auditor).recordFailure("usr_x", "pat_1", PiiField.CITIZEN_ID, PiiAccessFailureReason.NOT_AUTHORIZED);
    }

    @Test
    @DisplayName("An unauthorized user should get the same answer whether or not the patient exists")
    void doesNotRevealWhichPatientsExist() {
        when(patientRepository.findById("pat_missing")).thenReturn(Optional.empty());

        assertCode(() -> service.unmask("usr_x", "NURSE", "pat_missing", PiiField.CITIZEN_ID), "PAT_006");
        assertCode(() -> service.unmask("usr_x", "NURSE", "pat_1", PiiField.CITIZEN_ID), "PAT_006");
    }

    @Test
    @DisplayName("An authorized user asking for an unknown patient should get 404 and the attempt should be audited")
    void unknownPatient() {
        when(patientRepository.findById("pat_missing")).thenReturn(Optional.empty());

        assertCode(() -> service.unmask("usr_rec", "RECEPTIONIST", "pat_missing", PiiField.CITIZEN_ID), "PAT_001");

        verify(auditor).recordFailure("usr_rec", "pat_missing", PiiField.CITIZEN_ID, PiiAccessFailureReason.PATIENT_NOT_FOUND);
    }

    @Test
    @DisplayName("An attribute the patient never had should give a dedicated error, audited")
    void valueNotSet() {
        patient.setCitizenId(null);

        assertCode(() -> service.unmask("usr_rec", "RECEPTIONIST", "pat_1", PiiField.CITIZEN_ID), "PAT_007");

        verify(auditor).recordFailure("usr_rec", "pat_1", PiiField.CITIZEN_ID, PiiAccessFailureReason.VALUE_NOT_SET);
    }

    @Test
    @DisplayName("A value that cannot be decrypted should give a generic error that leaks nothing, audited")
    void decryptionFailure() {
        patient.setPhoneNumber("0901234567"); // legacy plaintext, never encrypted

        assertThatThrownBy(() -> service.unmask("usr_rec", "RECEPTIONIST", "pat_1", PiiField.PHONE_NUMBER))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("PAT_008");
                    assertThat(e.getMessage()).doesNotContain("0901234567");
                });

        verify(auditor).recordFailure("usr_rec", "pat_1", PiiField.PHONE_NUMBER, PiiAccessFailureReason.DECRYPTION_FAILED);
        verify(auditor, never()).recordSuccess(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("An attribute that is never shown masked should be rejected as a bad parameter, before any lookup")
    void rejectsAttributeOutsideMaskScope() {
        assertCode(() -> service.unmask("usr_rec", "RECEPTIONIST", "pat_1", PiiField.HEALTH_INSURANCE_NUMBER),
                "SYS_006");

        verifyNoInteractions(patientRepository, auditor);
    }

    @Test
    @DisplayName("Nothing should be revealed when the audit entry cannot be written")
    void auditFailureBlocksTheReveal() {
        doThrow(new IllegalStateException("audit store down")).when(auditor)
                .recordSuccess("usr_rec", "pat_1", PiiField.CITIZEN_ID);

        assertThatThrownBy(() -> service.unmask("usr_rec", "RECEPTIONIST", "pat_1", PiiField.CITIZEN_ID))
                .isInstanceOf(IllegalStateException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CITIZEN_ID));
    }

    @Test
    @DisplayName("The response should not print the plaintext when logged")
    void responseToStringHidesTheValue() {
        UnmaskResponse response = service.unmask("usr_rec", "RECEPTIONIST", "pat_1", PiiField.CITIZEN_ID);

        assertThat(response.toString()).doesNotContain(CITIZEN_ID).contains("CITIZEN_ID");
    }

    @ParameterizedTest
    @EnumSource(value = PiiField.class, names = {"CITIZEN_ID", "PHONE_NUMBER", "EMERGENCY_CONTACT_PHONE"})
    @DisplayName("A patient whose identity is not entered yet has nothing to reveal: PAT_007, audited as a missing value")
    void aTemporaryPatientHasNothingToReveal(PiiField attribute) {
        patient.setIsTemporary(true);

        assertCode(() -> service.unmask("usr_rec", "RECEPTIONIST", "pat_1", attribute), "PAT_007");

        verify(auditor).recordFailure("usr_rec", "pat_1", attribute, PiiAccessFailureReason.VALUE_NOT_SET);
        verify(auditor, never()).recordSuccess(anyString(), anyString(), any(PiiField.class));
    }
}
