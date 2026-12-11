package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.inpatient.RecordProgressNoteRequest;
import com.hpms.dto.response.inpatient.ProgressNoteResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.InpatientProgressNote;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.InpatientProgressNoteRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The daily course of an inpatient record: what a note writes, who may chart and read, and every refusal. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InpatientProgressNoteServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T07:30:00Z");
    private static final Pageable PAGE = PageRequest.of(0, 20);
    private static final String USER_ID = "usr_doctor";
    private static final String ATTENDING_ID = "NV-26-0005";
    private static final String OTHER_DOCTOR_ID = "NV-26-0007";
    private static final String INPATIENT_ID = "BA-26-0058";
    private static final String WARD_CODE = "DEP_INPATIENT";
    private static final String NEW_NOTE_CODE = "PN-26-0001";
    private static final String KEY = "0f8b2c4e-9a1d-4c7e";
    private static final String NARRATIVE = "Bệnh nhân hết sốt, ho giảm, SpO2 96% khí phòng.";

    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private InpatientProgressNoteRepository noteRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private InpatientProgressNoteServiceImpl service;
    private MedicalStaff attendingDoctor;
    private InpatientRecord record;

    @BeforeEach
    void setUp() {
        attendingDoctor = MedicalStaff.builder().staffId(ATTENDING_ID).fullName("BS. Lê Thu Hà").build();
        Department ward = Department.builder().departmentCode(WARD_CODE).departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").build();
        record = InpatientRecord.builder().inpatientId(INPATIENT_ID).admittingDepartment(ward)
                .attendingDoctor(attendingDoctor).status("UNDER_TREATMENT").build();

        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(ATTENDING_ID));
        when(medicalStaffRepository.getReferenceById(ATTENDING_ID)).thenReturn(attendingDoctor);
        when(inpatientRepository.findByIdForShare(INPATIENT_ID)).thenReturn(Optional.of(record));
        when(inpatientRepository.findById(INPATIENT_ID)).thenReturn(Optional.of(record));
        when(noteRepository.findByInpatientAndIdempotencyKey(INPATIENT_ID, KEY)).thenReturn(Optional.empty());
        when(noteRepository.saveAndFlush(any(InpatientProgressNote.class))).thenAnswer(call -> call.getArgument(0));
        when(codeGenerator.next("PN")).thenReturn(NEW_NOTE_CODE);
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        EncounterAccessPolicy accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, null);
        service = new InpatientProgressNoteServiceImpl(inpatientRepository, noteRepository, medicalStaffRepository,
                accessPolicy, codeGenerator, audit, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static RecordProgressNoteRequest request(String narrative) {
        return new RecordProgressNoteRequest(narrative, "Đáp ứng tốt với kháng sinh", "Phổi phải còn ran ẩm nhẹ",
                "Giữ nguyên phác đồ");
    }

    private InpatientProgressNote storedNote(String requestFingerprint, MedicalStaff writer) {
        return InpatientProgressNote.builder().noteId("PN-26-0001").inpatientRecord(record).doctor(writer)
                .noteDateTime(NOW).clinicalNarrative(NARRATIVE).idempotencyKey(KEY)
                .requestFingerprint(requestFingerprint).build();
    }

    private static Caller callerOf(String userId, String role, String... departments) {
        return new Caller(userId, role, List.of(departments));
    }

    // ------------------------------------------------------------------
    // What a note writes
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The doctor in charge charts a note: the server sets the time and the doctor, and the add is traced")
    void doctorInChargeChartsNote() {
        Idempotent<ProgressNoteResponse> charted = service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID);

        assertThat(charted.replayed()).isFalse();
        assertThat(charted.body().noteId()).isEqualTo(NEW_NOTE_CODE);
        assertThat(charted.body().inpatientId()).isEqualTo(INPATIENT_ID);
        assertThat(charted.body().recordedAt()).isEqualTo(NOW);
        assertThat(charted.body().doctor().staffId()).isEqualTo(ATTENDING_ID);
        assertThat(charted.body().clinicalNarrative()).isEqualTo(NARRATIVE);
        assertThat(charted.body().treatmentAdjustments()).isEqualTo("Giữ nguyên phác đồ");

        ArgumentCaptor<InpatientProgressNote> saved = ArgumentCaptor.forClass(InpatientProgressNote.class);
        verify(noteRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getIdempotencyKey()).isEqualTo(KEY);
        assertThat(saved.getValue().getRequestFingerprint()).hasSize(64);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_ADD), eq(AuditConstants.ENTITY_INPATIENT_NOTE),
                eq(NEW_NOTE_CODE), anyString());
    }

    @Test
    @DisplayName("The trace holds codes only, never the text of the note")
    void traceHoldsNoClinicalText() {
        service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_ADD), eq(AuditConstants.ENTITY_INPATIENT_NOTE),
                eq(NEW_NOTE_CODE), diff.capture());
        assertThat(diff.getValue()).contains(INPATIENT_ID, ATTENDING_ID)
                .doesNotContain("hết sốt").doesNotContain("kháng sinh");
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A missing or malformed key is refused with CLI_011 before anything is read")
    void keyIsRequired() {
        for (String badKey : new String[]{null, "", "short", "has space in the key!!", "k".repeat(65)}) {
            assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), badKey, USER_ID))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_011"));
        }

        verify(inpatientRepository, never()).findByIdForShare(anyString());
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("A record that does not exist is refused with INP_006 and the refusal is traced")
    void unknownRecord() {
        when(inpatientRepository.findByIdForShare(INPATIENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_006"));
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_INPATIENT_NOTE), eq(INPATIENT_ID), anyString());
    }

    @Test
    @DisplayName("A doctor who is not in charge of the record is refused with INP_008 and nothing is written")
    void doctorNotInCharge() {
        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(OTHER_DOCTOR_ID));

        assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_008"));
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("An account with no staff profile is refused with INP_008")
    void accountWithoutStaffProfile() {
        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_008"));
    }

    @Test
    @DisplayName("A record waiting for a bed or discharged takes no note: INP_007")
    void recordNotUnderTreatment() {
        for (String status : new String[]{"INITIALIZED", "DISCHARGED", "CANCELLED"}) {
            record.setStatus(status);

            assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_007"));
        }

        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Who is not in charge is told so before the state of the record, which is not revealed to them")
    void doctorIsCheckedBeforeState() {
        record.setStatus("DISCHARGED");
        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(OTHER_DOCTOR_ID));

        assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_008"));
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The same key and content again is answered with the first note, no code is drawn and nothing is written")
    void retryIsReplayed() {
        service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID);
        ArgumentCaptor<InpatientProgressNote> first = ArgumentCaptor.forClass(InpatientProgressNote.class);
        verify(noteRepository).saveAndFlush(first.capture());
        when(noteRepository.findByInpatientAndIdempotencyKey(INPATIENT_ID, KEY)).thenReturn(Optional.of(
                storedNote(first.getValue().getRequestFingerprint(), attendingDoctor)));

        Idempotent<ProgressNoteResponse> again = service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID);

        assertThat(again.replayed()).isTrue();
        assertThat(again.body().noteId()).isEqualTo("PN-26-0001");
        verify(noteRepository, times(1)).saveAndFlush(any());
        verify(codeGenerator, times(1)).next("PN");
    }

    @Test
    @DisplayName("The same key with another content is refused with INP_009")
    void keyReusedForOtherContent() {
        when(noteRepository.findByInpatientAndIdempotencyKey(INPATIENT_ID, KEY))
                .thenReturn(Optional.of(storedNote("0".repeat(64), attendingDoctor)));

        assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_009"));
        verify(noteRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Only the doctor who wrote the note is answered with it on a retry")
    void replayIsForTheWriterOnly() {
        when(noteRepository.findByInpatientAndIdempotencyKey(INPATIENT_ID, KEY))
                .thenReturn(Optional.of(storedNote("0".repeat(64), attendingDoctor)));
        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(OTHER_DOCTOR_ID));

        assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_008"));
    }

    @Test
    @DisplayName("Two identical requests at once: the one the unique index refuses answers like a retry")
    void lostRaceAnswersLikeRetry() {
        // The winner stored the same content, so its fingerprint is the one this request computed for its insert.
        when(noteRepository.saveAndFlush(any(InpatientProgressNote.class))).thenAnswer(call -> {
            InpatientProgressNote tried = call.getArgument(0);
            when(noteRepository.findByInpatientAndIdempotencyKey(INPATIENT_ID, KEY)).thenReturn(
                    Optional.of(storedNote(tried.getRequestFingerprint(), attendingDoctor)));
            throw new DataIntegrityViolationException("uq_progress_note_idempotency");
        });

        Idempotent<ProgressNoteResponse> answer = service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID);

        assertThat(answer.replayed()).isTrue();
        assertThat(answer.body().noteId()).isEqualTo("PN-26-0001");
    }

    @Test
    @DisplayName("A database refusal with no note behind the key is read as a record that left the treatment: INP_007")
    void databaseRefusesNoteForRecordNotUnderTreatment() {
        when(noteRepository.saveAndFlush(any(InpatientProgressNote.class)))
                .thenThrow(new DataIntegrityViolationException("not under treatment"));

        assertThatThrownBy(() -> service.recordNote(INPATIENT_ID, request(NARRATIVE), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_007"));
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_INPATIENT_NOTE), eq(INPATIENT_ID), anyString());
    }

    // ------------------------------------------------------------------
    // Reading the history
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A nurse of the treating department reads the notes, and the read is traced with the count only")
    void nurseOfDepartmentReads() {
        when(noteRepository.findHistory(INPATIENT_ID, PAGE)).thenReturn(
                new PageImpl<>(List.of(storedNote("f", attendingDoctor)), PAGE, 1));

        Page<ProgressNoteResponse> notes = service.listNotes(
                callerOf("usr_nurse", "NURSE", WARD_CODE), INPATIENT_ID, PAGE);

        assertThat(notes.getContent()).singleElement()
                .satisfies(note -> assertThat(note.doctor().fullName()).isEqualTo("BS. Lê Thu Hà"));
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW),
                eq(AuditConstants.ENTITY_INPATIENT_NOTE), eq(INPATIENT_ID), diff.capture());
        assertThat(diff.getValue()).contains("1").doesNotContain("hết sốt");
    }

    @Test
    @DisplayName("The doctor in charge reads the notes even from another department")
    void doctorInChargeReads() {
        when(noteRepository.findHistory(INPATIENT_ID, PAGE)).thenReturn(Page.empty(PAGE));

        Page<ProgressNoteResponse> notes = service.listNotes(
                callerOf(USER_ID, "DOCTOR", "DEP_CARDIOLOGY"), INPATIENT_ID, PAGE);

        assertThat(notes.getContent()).isEmpty();
    }

    @Test
    @DisplayName("A caller of another department is answered as if the record did not exist: INP_006, traced")
    void foreignDepartmentCannotRead() {
        when(medicalStaffRepository.findStaffIdByAccountId("usr_nurse")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listNotes(
                callerOf("usr_nurse", "NURSE", "DEP_CARDIOLOGY"), INPATIENT_ID, PAGE))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_006"));
        verify(noteRepository, never()).findHistory(anyString(), any());
        verify(audit).recordRefusal(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW),
                eq(AuditConstants.ENTITY_INPATIENT_NOTE), eq(INPATIENT_ID), anyString());
    }

    @Test
    @DisplayName("A record that does not exist is INP_006 for a reader too")
    void unknownRecordForReader() {
        when(inpatientRepository.findById("BA-26-9999")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listNotes(callerOf("usr_nurse", "NURSE", WARD_CODE), "BA-26-9999", PAGE))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_006"));
    }
}
