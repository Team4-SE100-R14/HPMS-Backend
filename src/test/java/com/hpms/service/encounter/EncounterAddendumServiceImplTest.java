package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.response.encounter.AddendumResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalAddendum;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalAddendumRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.impl.EncounterAddendumServiceImpl;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterAddendumServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-14T04:00:00Z");
    private static final String ENCOUNTER_ID = "PK-26-0001";
    private static final String USER = "usr_doctor";
    private static final String DOCTOR = "NV-26-0002";
    private static final AddendumRequest REQUEST =
            new AddendumRequest("Bổ sung kết quả đo huyết áp", "Ghi nhầm chỉ số");

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private ClinicalAddendumRepository addendumRepository;
    @Mock private MedicalStaffRepository staffRepository;
    @Mock private EncounterAccessPolicy accessPolicy;
    @Mock private CodeGenerator codeGenerator;
    @Mock private AccountAuditRecorder audit;

    private EncounterAddendumServiceImpl service;
    private ClinicalEncounter encounter;

    @BeforeEach
    void setUp() {
        service = new EncounterAddendumServiceImpl(encounterRepository, addendumRepository, staffRepository,
                accessPolicy, codeGenerator, audit, Clock.fixed(NOW, ZoneOffset.UTC));
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER_ID)
                .patient(Patient.builder().patientId("BN-26-0001").build())
                .doctor(MedicalStaff.builder().staffId("NV-26-0001").build())
                .chiefComplaint("Đau đầu").treatmentConclusion("Uống thuốc đủ liều")
                .status("COMPLETED").isLocked(true).build();
        when(encounterRepository.findById(ENCOUNTER_ID)).thenReturn(Optional.of(encounter));
        when(accessPolicy.staffIdOf(USER)).thenReturn(Optional.of(DOCTOR));
        when(accessPolicy.mayManageAddenda(DOCTOR, encounter)).thenReturn(true);
        when(codeGenerator.next("ADD")).thenReturn("ADD-26-0001");
        when(staffRepository.getReferenceById(DOCTOR))
                .thenReturn(MedicalStaff.builder().staffId(DOCTOR).fullName("BS. Trần").build());
        when(addendumRepository.save(any(ClinicalAddendum.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    @DisplayName("An addendum on a locked encounter should get its own code, author and time, be locked and be audited")
    void addsAddendum() {
        AddendumResponse response = service.add(ENCOUNTER_ID, REQUEST, USER);

        ArgumentCaptor<ClinicalAddendum> saved = ArgumentCaptor.forClass(ClinicalAddendum.class);
        verify(addendumRepository).save(saved.capture());
        assertThat(saved.getValue().getAddendumId()).isEqualTo("ADD-26-0001");
        assertThat(saved.getValue().getCreatedByDoctor().getStaffId()).isEqualTo(DOCTOR);
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getIsLocked()).isTrue();
        assertThat(response.addendumId()).isEqualTo("ADD-26-0001");
        assertThat(response.createdByName()).isEqualTo("BS. Trần");
        verify(audit).record(eq(USER), eq("ADD"), eq("clinical_addendum"), eq("ADD-26-0001"),
                contains(ENCOUNTER_ID));
    }

    @Test
    @DisplayName("Adding an addendum should leave the signed encounter exactly as it was")
    void encounterIsUntouched() {
        Instant completion = Instant.parse("2026-11-14T03:00:00Z");
        encounter.setCompletionTime(completion);

        service.add(ENCOUNTER_ID, REQUEST, USER);

        assertThat(encounter.getStatus()).isEqualTo("COMPLETED");
        assertThat(encounter.getIsLocked()).isTrue();
        assertThat(encounter.getTreatmentConclusion()).isEqualTo("Uống thuốc đủ liều");
        assertThat(encounter.getCompletionTime()).isEqualTo(completion);
        verify(encounterRepository, never()).save(any());
    }

    @Test
    @DisplayName("An unknown encounter should be CLI_001")
    void unknownEncounter() {
        when(encounterRepository.findById("PK-26-9999")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.add("PK-26-9999", REQUEST, USER)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(ClinicalErrorCode.ENCOUNTER_NOT_FOUND.code()));
    }

    @Test
    @DisplayName("A doctor without access should be refused, audited, and no addendum saved")
    void noAccess() {
        when(accessPolicy.mayManageAddenda(DOCTOR, encounter)).thenReturn(false);

        assertThatThrownBy(() -> service.add(ENCOUNTER_ID, REQUEST, USER)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED.code()));
        verify(audit).recordRefusal(eq(USER), eq("ADD"), eq("clinical_addendum"), eq(ENCOUNTER_ID),
                contains("NO_ACCESS_TO_ENCOUNTER"));
        verify(addendumRepository, never()).save(any());
    }

    @Test
    @DisplayName("An encounter that is not completed and locked should be CLI_010, audited, and no addendum saved")
    void encounterNotLocked() {
        encounter.setStatus("IN_PROGRESS");
        encounter.setIsLocked(false);

        assertThatThrownBy(() -> service.add(ENCOUNTER_ID, REQUEST, USER)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(ClinicalErrorCode.ENCOUNTER_NOT_LOCKED.code()));
        verify(audit).recordRefusal(eq(USER), eq("ADD"), eq("clinical_addendum"), eq(ENCOUNTER_ID),
                contains("ENCOUNTER_NOT_LOCKED"));
        verify(addendumRepository, never()).save(any());
    }

    @Test
    @DisplayName("Listing should return the addenda in the repository order")
    void lists() {
        ClinicalAddendum first = ClinicalAddendum.builder().addendumId("ADD-26-0001").encounter(encounter)
                .addendumContent("a").reasonForAddendum("r").createdAt(NOW)
                .createdByDoctor(MedicalStaff.builder().staffId(DOCTOR).fullName("BS. Trần").build()).build();
        when(addendumRepository.findByEncounterOrdered(ENCOUNTER_ID)).thenReturn(List.of(first));

        assertThat(service.list(ENCOUNTER_ID, USER)).extracting(AddendumResponse::addendumId)
                .containsExactly("ADD-26-0001");
    }

    @Test
    @DisplayName("Listing without access should be refused and audited")
    void listWithoutAccess() {
        when(accessPolicy.mayManageAddenda(DOCTOR, encounter)).thenReturn(false);

        assertThatThrownBy(() -> service.list(ENCOUNTER_ID, USER)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED.code()));
        verify(audit).recordRefusal(eq(USER), eq("VIEW"), eq("clinical_addendum"), eq(ENCOUNTER_ID),
                contains("NO_ACCESS_TO_ENCOUNTER"));
    }
}
