package com.hpms.service.patient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.patient.SearchPatientRequest;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.patient.PatientSearchRow;
import com.hpms.service.patient.cache.PatientDetailCache;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PatientSearchServiceImplTest {

    @Mock private PatientRepository patientRepository;
    @Mock private PiiProtector protector;
    @Mock private AccountAuditRecorder audit;
    @Mock private PatientDetailCache detailCache;

    private PatientSearchServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PatientSearchServiceImpl(patientRepository, protector, audit, detailCache);
    }

    @Test
    @DisplayName("Searches by fullName alone when at least 2 characters are supplied")
    void searchesByNameAlone() {
        PatientSearchRow row = new PatientSearchRow(
                "BN-26-0001", "HSSK-26-0001", "Nguyễn Văn An", LocalDate.of(1990, 5, 1),
                "MALE", "enc_cccd", "enc_phone", LocalDate.of(2026, 12, 1));
        when(patientRepository.searchByName(eq("%nguyen van%"), any())).thenReturn(List.of(row));
        when(protector.maskedView(PiiField.CITIZEN_ID, "enc_cccd")).thenReturn("079xxxxxx123");
        when(protector.maskedView(PiiField.PHONE_NUMBER, "enc_phone")).thenReturn("090xxxx567");

        List<PatientSummaryResponse> results = service.search(
                new SearchPatientRequest(null, null, "  Nguyễn   Văn ", null), "usr_rec_01");

        assertThat(results).singleElement().satisfies(item -> {
            assertThat(item.patientId()).isEqualTo("BN-26-0001");
            assertThat(item.fullName()).isEqualTo("Nguyễn Văn An");
        });
        verify(audit).record(eq("usr_rec_01"), eq(AuditConstants.ACTION_VIEW),
                eq(AuditConstants.ENTITY_PATIENT_SEARCH), eq(null), contains("\"criterion\":\"NAME\""));
    }

    @Test
    @DisplayName("Rejects 1-character name without DOB and DOB without name with PAT_010")
    void rejectsTooShortNameOrDobOnly() {
        assertThatThrownBy(() -> service.search(
                new SearchPatientRequest(null, null, "A", null), "usr_rec_01"))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getCode())
                .isEqualTo(PatientErrorCode.SEARCH_CRITERIA_INVALID.code());

        assertThatThrownBy(() -> service.search(
                new SearchPatientRequest(null, null, null, LocalDate.of(1990, 5, 1)), "usr_rec_01"))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getCode())
                .isEqualTo(PatientErrorCode.SEARCH_CRITERIA_INVALID.code());

        verifyNoInteractions(patientRepository);
    }
}
