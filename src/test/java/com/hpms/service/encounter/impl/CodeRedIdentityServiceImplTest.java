package com.hpms.service.encounter.impl;

import com.hpms.config.CodeRedProperties;
import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.encounter.UnidentifiedCodeRedResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.UnidentifiedCodeRedRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.service.patient.cache.PatientDetailCache;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.ProtectedPii;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CodeRedIdentityServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-17T08:00:00Z");
    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private PatientRepository patientRepository;
    @Mock private PiiProtector protector;
    @Mock private PatientDetailCache detailCache;
    @Mock private AccountAuditRecorder audit;

    private CodeRedIdentityServiceImpl service;
    private Patient temporary;
    private ClinicalEncounter encounter;

    @BeforeEach
    void setUp() {
        temporary = Patient.builder().patientId("BN-26-0450").fullName("CODE RED - 0450")
                .dateOfBirth(LocalDate.of(1900, 1, 1)).gender("OTHER").phoneNumber("enc-placeholder")
                .emergencyContactName("Chưa xác định").emergencyContactPhone("enc-placeholder")
                .isTemporary(true).registrationDate(LocalDate.of(2026, 11, 17)).build();
        HealthRecord record = HealthRecord.builder().recordId("HSSK-26-0450").patient(temporary).build();
        encounter = ClinicalEncounter.builder().encounterId("PK-26-0103").patient(temporary).healthRecord(record)
                .chiefComplaint("Ngưng tim").isCodeRed(true).build();
        when(encounterRepository.findCodeRedForUpdate("PK-26-0103")).thenReturn(Optional.of(encounter));
        when(protector.protect(any(PiiField.class), anyString()))
                .thenAnswer(call -> new ProtectedPii("enc:" + call.getArgument(1), "hash:" + call.getArgument(1)));
        when(protector.protect(any(PiiField.class), eq(null))).thenReturn(ProtectedPii.EMPTY);
        service = new CodeRedIdentityServiceImpl(encounterRepository, patientRepository, protector, detailCache,
                audit, new CodeRedProperties(Duration.ofHours(12), Duration.ofHours(1), Duration.ofMinutes(30)),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static RegisterPatientRequest identity() {
        return new RegisterPatientRequest("Nguyễn Văn An", LocalDate.of(1985, 8, 15), "MALE", "0901234567",
                "Nguyễn Thị Bình", "0912345678", "079085012345", "DN4797912345678", "12 Lê Lợi, Quận 1");
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    // ---------------- completing the identity ----------------

    @Test
    @DisplayName("The placeholders are replaced by the identity entered and the patient stops being temporary")
    void completesTheIdentity() {
        PatientSummaryResponse response = service.completeIdentity("PK-26-0103", identity(), "usr_r");

        assertThat(temporary.getFullName()).isEqualTo("Nguyễn Văn An");
        assertThat(temporary.getDateOfBirth()).isEqualTo(LocalDate.of(1985, 8, 15));
        assertThat(temporary.getGender()).isEqualTo("MALE");
        assertThat(temporary.getCitizenId()).isEqualTo("enc:079085012345");
        assertThat(temporary.getCitizenIdHash()).isEqualTo("hash:079085012345");
        assertThat(temporary.getPhoneNumber()).isEqualTo("enc:0901234567");
        assertThat(temporary.getPhoneNumberHash()).isEqualTo("hash:0901234567");
        assertThat(temporary.getHealthInsuranceNumber()).isEqualTo("enc:DN4797912345678");
        assertThat(temporary.getEmergencyContactName()).isEqualTo("Nguyễn Thị Bình");
        assertThat(temporary.getEmergencyContactPhone()).isEqualTo("enc:0912345678");
        assertThat(temporary.getAddress()).isEqualTo("12 Lê Lợi, Quận 1");
        assertThat(temporary.getIsTemporary()).isFalse();
        assertThat(temporary.getUpdatedAt()).isEqualTo(NOW);
        verify(patientRepository).saveAndFlush(temporary);

        assertThat(response.patientId()).isEqualTo("BN-26-0450");
        assertThat(response.healthRecordId()).isEqualTo("HSSK-26-0450");
        assertThat(response.fullName()).isEqualTo("Nguyễn Văn An");
        assertThat(response.citizenIdMasked()).startsWith("079").endsWith("345").doesNotContain("085012");
        assertThat(response.phoneNumberMasked()).startsWith("090").endsWith("567");
    }

    @Test
    @DisplayName("The optional citizen ID, insurance number and address may stay empty")
    void optionalFieldsMayBeEmpty() {
        RegisterPatientRequest minimal = new RegisterPatientRequest("Nguyễn Văn An", LocalDate.of(1985, 8, 15),
                "MALE", "0901234567", "Nguyễn Thị Bình", "0912345678", null, null, null);

        service.completeIdentity("PK-26-0103", minimal, "usr_r");

        assertThat(temporary.getIsTemporary()).isFalse();
        assertThat(temporary.getCitizenId()).isNull();
        assertThat(temporary.getCitizenIdHash()).isNull();
        assertThat(temporary.getHealthInsuranceNumber()).isNull();
        assertThat(temporary.getAddress()).isNull();
    }

    @Test
    @DisplayName("The change is audited with the temporary name it replaced, and the cached detail is forgotten")
    void auditsAndEvicts() {
        service.completeIdentity("PK-26-0103", identity(), "usr_r");

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_r"), eq("UPDATE"), eq("patient"), eq("BN-26-0450"), diff.capture());
        assertThat(diff.getValue()).contains("CODE RED - 0450", "PK-26-0103", "previousTemporary");
        assertThat(diff.getValue()).doesNotContain("079085012345", "0901234567", "Nguyễn Văn An");
        verify(detailCache).evict("BN-26-0450");
    }

    @Test
    @DisplayName("A visit that is not a Code Red visit, or does not exist, is ENC_008")
    void unknownVisit() {
        when(encounterRepository.findCodeRedForUpdate("PK-26-9999")).thenReturn(Optional.empty());

        assertRefusedWith(() -> service.completeIdentity("PK-26-9999", identity(), "usr_r"), "ENC_008");

        verify(patientRepository, never()).saveAndFlush(any(Patient.class));
    }

    @Test
    @DisplayName("An identity that was entered already is ENC_007 and nothing is overwritten")
    void identityAlreadyCompleted() {
        temporary.setIsTemporary(false);

        assertRefusedWith(() -> service.completeIdentity("PK-26-0103", identity(), "usr_r"), "ENC_007");

        assertThat(temporary.getFullName()).isEqualTo("CODE RED - 0450");
        verify(patientRepository, never()).saveAndFlush(any(Patient.class));
        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("A citizen ID or an insurance number that belongs to another patient is refused and nothing changes")
    void duplicateIdentifiers() {
        when(patientRepository.existsByCitizenIdHash("hash:079085012345")).thenReturn(true);
        assertRefusedWith(() -> service.completeIdentity("PK-26-0103", identity(), "usr_r"), "PAT_002");

        when(patientRepository.existsByCitizenIdHash("hash:079085012345")).thenReturn(false);
        when(patientRepository.existsByHealthInsuranceNumberHash("hash:DN4797912345678")).thenReturn(true);
        assertRefusedWith(() -> service.completeIdentity("PK-26-0103", identity(), "usr_r"), "PAT_009");

        assertThat(temporary.getIsTemporary()).isTrue();
        assertThat(temporary.getFullName()).isEqualTo("CODE RED - 0450");
        verify(patientRepository, never()).saveAndFlush(any(Patient.class));
    }

    // ---------------- the list of cases waiting for an identity ----------------

    private void oneUnidentified() {
        UnidentifiedCodeRedRow row = new UnidentifiedCodeRedRow("PK-26-0103", "BN-26-0450", "CODE RED - 0450", 3,
                LocalDate.of(2026, 11, 17), "WAITING", "Ngưng tim", Instant.parse("2026-11-17T03:30:00Z"));
        when(encounterRepository.findUnidentifiedCodeRed(PAGE)).thenReturn(new PageImpl<>(List.of(row), PAGE, 1));
    }

    @Test
    @DisplayName("A receptionist reads the cases waiting for an identity, with the hours each has waited")
    void receptionistListsThem() {
        oneUnidentified();

        Page<UnidentifiedCodeRedResponse> page = service.listUnidentified(
                new QueueViewer("usr_r", "RECEPTIONIST", Set.of()), PAGE);

        assertThat(page.getContent()).singleElement().satisfies(item -> {
            assertThat(item.encounterId()).isEqualTo("PK-26-0103");
            assertThat(item.temporaryName()).isEqualTo("CODE RED - 0450");
            assertThat(item.patientCondition()).isEqualTo("Ngưng tim");
            assertThat(item.waitingHours()).isEqualTo(4);
            // started 03:30, due 12 hours later; it is 08:00, so not overdue yet
            assertThat(item.identityDueAt()).isEqualTo(Instant.parse("2026-11-17T15:30:00Z"));
            assertThat(item.overdue()).isFalse();
        });
        verify(audit).record(eq("usr_r"), eq("VIEW"), eq("clinical_encounter.queue"), eq(null), anyString());
    }

    @Test
    @DisplayName("A nurse of the emergency department may read it; a nurse of another department or a doctor may not")
    void nurseListsThemOnlyInTheEmergencyDepartment() {
        oneUnidentified();

        assertThat(service.listUnidentified(new QueueViewer("usr_n", "NURSE", Set.of("DEP_EMERGENCY")), PAGE)
                .getContent()).hasSize(1);

        assertRefusedWith(() -> service.listUnidentified(
                new QueueViewer("usr_n", "NURSE", Set.of("DEP_OUTPATIENT")), PAGE), "ENC_005");
        assertRefusedWith(() -> service.listUnidentified(
                new QueueViewer("usr_d", "DOCTOR", Set.of("DEP_OUTPATIENT")), PAGE), "ENC_005");
        assertRefusedWith(() -> service.listUnidentified(new QueueViewer("usr_a", "ADMIN", Set.of()), PAGE), "ENC_005");
    }

    @Test
    @DisplayName("A case that has waited longer than the time allowed is shown as overdue and stays in the list")
    void anOverdueCaseStaysInTheList() {
        UnidentifiedCodeRedRow old = new UnidentifiedCodeRedRow("PK-26-0100", "BN-26-0400", "CODE RED - 26-0400", 1,
                LocalDate.of(2026, 11, 16), "WAITING", "Hôn mê sâu", Instant.parse("2026-11-16T10:00:00Z"));
        when(encounterRepository.findUnidentifiedCodeRed(PAGE)).thenReturn(new PageImpl<>(List.of(old), PAGE, 1));

        Page<UnidentifiedCodeRedResponse> page = service.listUnidentified(
                new QueueViewer("usr_r", "RECEPTIONIST", Set.of()), PAGE);

        assertThat(page.getContent()).singleElement().satisfies(item -> {
            assertThat(item.identityDueAt()).isEqualTo(Instant.parse("2026-11-16T22:00:00Z"));
            assertThat(item.overdue()).isTrue();
            assertThat(item.waitingHours()).isEqualTo(22);
        });
    }
}
