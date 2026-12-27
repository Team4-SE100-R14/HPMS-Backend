package com.hpms.service.account.impl;

import com.hpms.dto.request.account.RegisterPatientAccountRequest;
import com.hpms.dto.response.account.PatientAccountResponse;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.service.security.ratelimit.AttemptLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientAccountServiceImplTest {

    private static final String CODE = "BN-26-0007";
    private static final String CITIZEN_ID = "079095000123";
    private static final LocalDate DATE_OF_BIRTH = LocalDate.of(1995, 7, 4);
    private static final String PASSWORD = "Patient#Pass123";
    private static final String ADDRESS = "203.0.113.9";

    @Mock private PatientRepository patientRepository;
    @Mock private UserAccountRepository userRepository;
    @Mock private AttemptLimiter limiter;
    @Mock private AccountAuditRecorder audit;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private PiiProtector protector;
    private PatientAccountServiceImpl service;
    private Patient patient;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 5);
        protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
        service = new PatientAccountServiceImpl(patientRepository, userRepository, protector, encoder, limiter, audit);

        patient = Patient.builder().patientId(CODE).fullName("Test Patient").dateOfBirth(DATE_OF_BIRTH)
                .gender("MALE").citizenIdHash(protector.searchHash(PiiField.CITIZEN_ID, CITIZEN_ID)).build();
        when(patientRepository.findById(CODE)).thenReturn(Optional.of(patient));
        when(limiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(true);
        when(userRepository.saveAndFlush(any(UserAccount.class))).thenAnswer(call -> call.getArgument(0));
    }

    private static RegisterPatientAccountRequest request(String code, String citizenId, LocalDate dob) {
        return new RegisterPatientAccountRequest(code, citizenId, dob, PASSWORD, true);
    }

    private static void assertRejected(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class, e -> {
            assertThat(e.getCode()).isEqualTo("ACC_012");
            assertThat(e.getMessage()).isEqualTo(AccountErrorCode.REGISTRATION_REJECTED.message());
        });
    }

    @Test
    @DisplayName("Should create a patient account on the matching record and link it")
    void registers() {
        PatientAccountResponse response = service.register(request(CODE, CITIZEN_ID, DATE_OF_BIRTH), ADDRESS);

        assertThat(response.patientCode()).isEqualTo(CODE);
        assertThat(response.username()).isEqualTo(CODE);

        ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
        verify(userRepository).saveAndFlush(saved.capture());
        UserAccount account = saved.getValue();
        assertThat(account.getUsername()).isEqualTo(CODE);
        assertThat(account.getRole()).isEqualTo("PATIENT");
        assertThat(account.getIsActive()).isTrue();
        assertThat(account.getMfaEnabled()).isTrue();
        assertThat(account.getMfaEnrolled()).isFalse();
        assertThat(account.getMustChangePassword()).isFalse();
        assertThat(encoder.matches(PASSWORD, account.getPasswordHash())).isTrue();
        assertThat(account.getPasswordHash()).doesNotContain(PASSWORD);

        assertThat(patient.getUser()).isSameAs(account);
        verify(patientRepository).save(patient);
        ArgumentCaptor<String> auditDiff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(account.getUserId()), eq("ADD"), eq("patient_account"), eq(CODE), auditDiff.capture());
        assertThat(auditDiff.getValue())
                .contains("\"healthDataConsent\":\"true\"")
                .doesNotContain(CITIZEN_ID)
                .doesNotContain(PASSWORD);
    }

    @Test
    @DisplayName("Every kind of mismatch should get the very same answer")
    void allMismatchesLookAlike() {
        Patient registered = Patient.builder().patientId("BN-26-0008").dateOfBirth(DATE_OF_BIRTH)
                .citizenIdHash(patient.getCitizenIdHash()).user(UserAccount.builder().userId("usr_x").build()).build();
        when(patientRepository.findById("BN-26-0008")).thenReturn(Optional.of(registered));
        Patient noHash = Patient.builder().patientId("BN-26-0009").dateOfBirth(DATE_OF_BIRTH).build();
        when(patientRepository.findById("BN-26-0009")).thenReturn(Optional.of(noHash));
        when(patientRepository.findById("BN-26-9999")).thenReturn(Optional.empty());

        assertRejected(() -> service.register(request("BN-26-9999", CITIZEN_ID, DATE_OF_BIRTH), ADDRESS)); // unknown code
        assertRejected(() -> service.register(request(CODE, CITIZEN_ID, DATE_OF_BIRTH.plusDays(1)), ADDRESS)); // wrong birth date
        assertRejected(() -> service.register(request(CODE, "079095000124", DATE_OF_BIRTH), ADDRESS)); // wrong citizen id
        assertRejected(() -> service.register(request("BN-26-0008", CITIZEN_ID, DATE_OF_BIRTH), ADDRESS)); // has an account
        assertRejected(() -> service.register(request("BN-26-0009", CITIZEN_ID, DATE_OF_BIRTH), ADDRESS)); // no citizen id on file

        verify(userRepository, never()).saveAndFlush(any());
        verify(patientRepository, never()).save(any());
        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("Should count the attempt per address and per patient code, with the agreed limits")
    void countsBothKeys() {
        service.register(request(CODE, CITIZEN_ID, DATE_OF_BIRTH), ADDRESS);

        verify(limiter).tryAcquire("patient-registration:address:" + ADDRESS, 30, Duration.ofHours(1));
        verify(limiter).tryAcquire("patient-registration:code:" + CODE, 5, Duration.ofMinutes(15));
    }

    @Test
    @DisplayName("Should refuse with 429 before looking anything up when the address is over its limit")
    void addressLimit() {
        when(limiter.tryAcquire(eq("patient-registration:address:" + ADDRESS), anyInt(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.register(request(CODE, CITIZEN_ID, DATE_OF_BIRTH), ADDRESS))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ACC_013"));

        verifyNoInteractions(patientRepository, userRepository);
        // The per-code counter still advanced, so rotating addresses does not get free guesses
        verify(limiter).tryAcquire(eq("patient-registration:code:" + CODE), anyInt(), any());
    }

    @Test
    @DisplayName("Should refuse with 429 even a correct request once the code is over its limit")
    void codeLimit() {
        when(limiter.tryAcquire(eq("patient-registration:code:" + CODE), anyInt(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.register(request(CODE, CITIZEN_ID, DATE_OF_BIRTH), ADDRESS))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ACC_013"));

        verifyNoInteractions(patientRepository, userRepository);
        verify(limiter).tryAcquire(eq("patient-registration:address:" + ADDRESS), anyInt(), any());
    }

    @Test
    @DisplayName("Should refuse, not let the request through unchecked, when attempts cannot be counted")
    void limiterUnavailable() {
        when(limiter.tryAcquire(anyString(), anyInt(), any())).thenThrow(new AppException(AccountErrorCode.RATE_LIMITER_UNAVAILABLE));

        assertThatThrownBy(() -> service.register(request(CODE, CITIZEN_ID, DATE_OF_BIRTH), ADDRESS))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ACC_014"));

        verifyNoInteractions(patientRepository, userRepository);
    }

    @Test
    @DisplayName("Two simultaneous registrations for one record should leave one winner and one ordinary rejection")
    void raceOnTheSameRecord() {
        when(userRepository.saveAndFlush(any(UserAccount.class))).thenThrow(new DataIntegrityViolationException("duplicate username"));

        assertRejected(() -> service.register(request(CODE, CITIZEN_ID, DATE_OF_BIRTH), ADDRESS));

        assertThat(patient.getUser()).isNull();
        verify(patientRepository, never()).save(any());
    }

    @Test
    @DisplayName("The request should not print the identity number or password when logged")
    void requestToStringHidesSecrets() {
        String text = request(CODE, CITIZEN_ID, DATE_OF_BIRTH).toString();

        assertThat(text).doesNotContain(CITIZEN_ID, PASSWORD).contains(CODE);
    }
}
