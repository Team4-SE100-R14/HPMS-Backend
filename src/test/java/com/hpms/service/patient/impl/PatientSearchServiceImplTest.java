package com.hpms.service.patient.impl;

import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.repository.patient.PatientDetailRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.patient.cache.PatientDetailCache;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The detail of one patient: what is shown, what is cached, and what is left out for a temporary patient. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientSearchServiceImplTest {

    @Mock private PatientRepository patientRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PatientDetailCache detailCache;

    private PiiProtector protector;
    private PatientSearchServiceImpl service;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) 7);
        protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
        when(detailCache.get(anyString())).thenReturn(Optional.empty());
        service = new PatientSearchServiceImpl(patientRepository, protector, audit, detailCache);
    }

    private PatientDetailRow ordinary() {
        return new PatientDetailRow("BN-26-0001", "HSSK-26-0001", "Nguyễn Văn An", LocalDate.of(1985, 8, 15), "MALE",
                protector.protect(PiiField.CITIZEN_ID, "079085012345").ciphertext(),
                protector.protect(PiiField.PHONE_NUMBER, "0901234567").ciphertext(), "Lê Thị B",
                protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, "0912345678").ciphertext(),
                LocalDate.of(2026, 11, 12), false);
    }

    /** What a Code Red patient is stored with: placeholders in the columns that cannot be empty. */
    private PatientDetailRow temporary() {
        return new PatientDetailRow("BN-26-0450", "HSSK-26-0450", "CODE RED - 26-0450", LocalDate.of(1900, 1, 1),
                "OTHER", null, protector.protect(PiiField.PHONE_NUMBER, "0000000000").ciphertext(), "Chưa xác định",
                protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, "0000000000").ciphertext(),
                LocalDate.of(2026, 11, 17), true);
    }

    @Test
    @DisplayName("An ordinary patient is shown as before, masked, with the temporary flag off")
    void anOrdinaryPatient() {
        when(patientRepository.findDetailByPatientId("BN-26-0001")).thenReturn(Optional.of(ordinary()));

        PatientDetailResponse detail = service.getDetail("BN-26-0001", "usr_r");

        assertThat(detail.temporary()).isFalse();
        assertThat(detail.fullName()).isEqualTo("Nguyễn Văn An");
        assertThat(detail.dateOfBirth()).isEqualTo(LocalDate.of(1985, 8, 15));
        assertThat(detail.gender()).isEqualTo("MALE");
        assertThat(detail.citizenIdMasked()).startsWith("079").endsWith("345").doesNotContain("085012");
        assertThat(detail.phoneNumberMasked()).startsWith("090").endsWith("567");
        assertThat(detail.emergencyContactName()).isEqualTo("Lê Thị B");
        assertThat(detail.emergencyContactPhoneMasked()).isNotNull();
    }

    @Test
    @DisplayName("A temporary patient is shown with its flag and without the placeholder date of birth, gender and phones")
    void aTemporaryPatient() {
        when(patientRepository.findDetailByPatientId("BN-26-0450")).thenReturn(Optional.of(temporary()));

        PatientDetailResponse detail = service.getDetail("BN-26-0450", "usr_r");

        assertThat(detail.temporary()).isTrue();
        assertThat(detail.patientId()).isEqualTo("BN-26-0450");
        assertThat(detail.healthRecordId()).isEqualTo("HSSK-26-0450");
        assertThat(detail.fullName()).isEqualTo("CODE RED - 26-0450");
        assertThat(detail.registrationDate()).isEqualTo(LocalDate.of(2026, 11, 17));
        assertThat(detail.dateOfBirth()).isNull();
        assertThat(detail.gender()).isNull();
        assertThat(detail.citizenIdMasked()).isNull();
        assertThat(detail.phoneNumberMasked()).isNull();
        assertThat(detail.emergencyContactName()).isNull();
        assertThat(detail.emergencyContactPhoneMasked()).isNull();
    }

    @Test
    @DisplayName("What is cached is what is shown, so a temporary patient never comes back from the cache with placeholders")
    void theCacheHoldsTheShownForm() {
        when(patientRepository.findDetailByPatientId("BN-26-0450")).thenReturn(Optional.of(temporary()));

        service.getDetail("BN-26-0450", "usr_r");

        ArgumentCaptor<PatientDetailResponse> cached = ArgumentCaptor.forClass(PatientDetailResponse.class);
        verify(detailCache).put(cached.capture());
        assertThat(cached.getValue().temporary()).isTrue();
        assertThat(cached.getValue().dateOfBirth()).isNull();
        assertThat(cached.getValue().gender()).isNull();
    }

    @Test
    @DisplayName("The view is audited the same way for a temporary patient")
    void theViewIsAudited() {
        when(patientRepository.findDetailByPatientId("BN-26-0450")).thenReturn(Optional.of(temporary()));

        service.getDetail("BN-26-0450", "usr_r");

        verify(audit).record(eq("usr_r"), eq("VIEW"), eq("patient"), eq("BN-26-0450"), anyString());
    }

    @Test
    @DisplayName("An unknown patient is PAT_001, audited as a refusal, and nothing is cached")
    void anUnknownPatient() {
        when(patientRepository.findDetailByPatientId("BN-26-9999")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getDetail("BN-26-9999", "usr_r"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("PAT_001"));

        verify(audit).recordRefusal(eq("usr_r"), eq("VIEW"), eq("patient"), eq("BN-26-9999"), anyString());
        verify(detailCache, never()).put(any(PatientDetailResponse.class));
    }
}
