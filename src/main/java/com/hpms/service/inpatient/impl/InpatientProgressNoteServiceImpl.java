package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.InpatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.inpatient.RecordProgressNoteRequest;
import com.hpms.dto.response.inpatient.ProgressNoteResponse;
import com.hpms.entity.inpatient.InpatientProgressNote;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.enums.InpatientStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.InpatientErrorCode;
import com.hpms.mapper.InpatientMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.inpatient.InpatientProgressNoteRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.inpatient.InpatientProgressNoteService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.SecretTokenUtil;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Charts the daily course of an inpatient record.
 *
 * <p><b>Transaction.</b> A note is added while the record's row is held {@code FOR SHARE}, the lock the charting of
 * vital signs takes too: a discharge, which updates the row, waits for the notes being added and a note cannot land
 * on a record being discharged. The database refuses a note for a record that is not under treatment as well.
 *
 * <p><b>Retries.</b> The client sends an {@code Idempotency-Key}. A request whose key and content match a note of the
 * record is answered with that note. Two identical requests running at once both pass the first look; the unique
 * index of the key refuses the second insert, and that request then answers like a retry.
 */
@Service
public class InpatientProgressNoteServiceImpl implements InpatientProgressNoteService {

    private static final Pattern IDEMPOTENCY_KEY_FORMAT = Pattern.compile(ClinicalConstants.IDEMPOTENCY_KEY_PATTERN);

    private final InpatientRecordRepository inpatientRepository;
    private final InpatientProgressNoteRepository noteRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate writeTransaction;
    private final TransactionTemplate readTransaction;

    public InpatientProgressNoteServiceImpl(InpatientRecordRepository inpatientRepository,
                                            InpatientProgressNoteRepository noteRepository,
                                            MedicalStaffRepository medicalStaffRepository,
                                            EncounterAccessPolicy accessPolicy,
                                            CodeGenerator codeGenerator,
                                            AccountAuditRecorder audit,
                                            Clock clock,
                                            PlatformTransactionManager transactionManager) {
        this.inpatientRepository = inpatientRepository;
        this.noteRepository = noteRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
    }

    @Override
    public Idempotent<ProgressNoteResponse> recordNote(String inpatientId, RecordProgressNoteRequest request,
                                                       String idempotencyKey, String actorUserId) {
        requireWellFormedKey(idempotencyKey);
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        String fingerprint = fingerprintOf(inpatientId, request);
        try {
            // A retry is answered before anything is checked again, and without taking a code or a lock.
            Optional<Idempotent<ProgressNoteResponse>> earlier = readTransaction.execute(
                    status -> replayOfEarlierRequest(inpatientId, staffId, idempotencyKey, fingerprint));
            if (earlier.isPresent()) {
                return earlier.get();
            }
            return writeTransaction.execute(transaction -> addNote(inpatientId, request,
                    idempotencyKey, fingerprint, staffId, actorUserId));
        } catch (DataIntegrityViolationException violation) {
            // Either the same request ran at the same time and its note is there now, or the database refused the
            // note for a record that left the treatment between the check and the insert.
            Optional<Idempotent<ProgressNoteResponse>> sameRequest = readTransaction.execute(
                    status -> replayOfEarlierRequest(inpatientId, staffId, idempotencyKey, fingerprint));
            if (sameRequest.isPresent()) {
                return sameRequest.get();
            }
            AppException refusal = new AppException(InpatientErrorCode.INPATIENT_NOT_UNDER_TREATMENT);
            recordRefusal(actorUserId, AuditConstants.ACTION_ADD, inpatientId, refusal);
            throw refusal;
        } catch (AppException refusal) {
            recordRefusal(actorUserId, AuditConstants.ACTION_ADD, inpatientId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the lock, the checks, the new note and its trace. */
    private Idempotent<ProgressNoteResponse> addNote(String inpatientId, RecordProgressNoteRequest request,
                                                     String idempotencyKey, String fingerprint, String staffId,
                                                     String actorUserId) {
        // The code comes first: drawing it clears the persistence context, which would detach anything loaded
        // before. A refused request rolls its number back with the transaction.
        String noteId = codeGenerator.next(InpatientConstants.NOTE_CODE_PREFIX);
        InpatientRecord record = inpatientRepository.findByIdForShare(inpatientId)
                .orElseThrow(() -> new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND));

        requireDoctorInCharge(staffId, record);
        requireUnderTreatment(record);

        Instant now = clock.instant();
        InpatientProgressNote note = noteRepository.saveAndFlush(InpatientProgressNote.builder()
                .noteId(noteId)
                .inpatientRecord(record)
                .doctor(medicalStaffRepository.getReferenceById(staffId))
                .noteDateTime(now)
                .clinicalNarrative(request.clinicalNarrative())
                .assessment(request.assessment())
                .examinationFindings(request.examinationFindings())
                .careInstructions(request.treatmentAdjustments())
                .idempotencyKey(idempotencyKey)
                .requestFingerprint(fingerprint)
                .createdAt(now)
                .build());
        recordNoteAdded(actorUserId, note, staffId);
        return Idempotent.fresh(InpatientMapper.toProgressNoteResponse(note));
    }

    @Override
    @Transactional
    public Page<ProgressNoteResponse> listNotes(Caller caller, String inpatientId, Pageable pageable) {
        InpatientRecord record = inpatientRepository.findById(inpatientId).orElse(null);
        if (record == null || !mayRead(caller, record)) {
            AppException refusal = new AppException(InpatientErrorCode.INPATIENT_RECORD_NOT_FOUND);
            recordRefusal(caller.userId(), AuditConstants.ACTION_VIEW, inpatientId, refusal);
            throw refusal;
        }
        Page<ProgressNoteResponse> notes = noteRepository.findHistory(inpatientId, pageable)
                .map(InpatientMapper::toProgressNoteResponse);

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_INPATIENT_NOTE, inpatientId,
                AuditJson.object().put("resultCount", String.valueOf(notes.getNumberOfElements())).build());
        return notes;
    }

    // ------------------------------------------------------------------
    // Who may read, who may write, and in which state
    // ------------------------------------------------------------------

    /** The doctor in charge, and anyone working in the department that treats the patient. */
    private boolean mayRead(Caller caller, InpatientRecord record) {
        Collection<String> departments = caller.departmentCodes();
        boolean worksInTreatingDepartment = departments != null
                && departments.contains(record.getAdmittingDepartment().getDepartmentCode());
        String staffId = accessPolicy.staffIdOf(caller.userId()).orElse(null);
        return worksInTreatingDepartment || isDoctorInCharge(staffId, record);
    }

    private static boolean isDoctorInCharge(String staffId, InpatientRecord record) {
        return staffId != null && staffId.equals(record.getAttendingDoctor().getStaffId());
    }

    /** Only the doctor in charge charts the course of the patient. */
    private static void requireDoctorInCharge(String staffId, InpatientRecord record) {
        if (!isDoctorInCharge(staffId, record)) {
            throw new AppException(InpatientErrorCode.NOT_ATTENDING_DOCTOR);
        }
    }

    /** A record that waits for a bed or was discharged takes no note. */
    private static void requireUnderTreatment(InpatientRecord record) {
        if (!InpatientStatus.UNDER_TREATMENT.name().equals(record.getStatus())) {
            throw new AppException(InpatientErrorCode.INPATIENT_NOT_UNDER_TREATMENT);
        }
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    /** A key must be sent, and must have the shape every idempotent operation of the system accepts. */
    private static void requireWellFormedKey(String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY_FORMAT.matcher(idempotencyKey).matches()) {
            throw new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
    }

    /**
     * The note an earlier request with this key added to the record, as a replay; empty when no note has the key.
     * Only the doctor who wrote the note is answered, and the same key with another content is refused. Must run
     * inside a transaction.
     */
    private Optional<Idempotent<ProgressNoteResponse>> replayOfEarlierRequest(String inpatientId, String staffId,
                                                                              String idempotencyKey,
                                                                              String fingerprint) {
        return noteRepository.findByInpatientAndIdempotencyKey(inpatientId, idempotencyKey)
                .map(note -> {
                    if (staffId == null || !staffId.equals(note.getDoctor().getStaffId())) {
                        throw new AppException(InpatientErrorCode.NOT_ATTENDING_DOCTOR);
                    }
                    if (!fingerprint.equals(note.getRequestFingerprint())) {
                        throw new AppException(InpatientErrorCode.PROGRESS_NOTE_KEY_REUSED);
                    }
                    return Idempotent.replay(InpatientMapper.toProgressNoteResponse(note));
                });
    }

    /** SHA-256 of what the request asks for. Each part is written with its length, so no two requests read alike. */
    private static String fingerprintOf(String inpatientId, RecordProgressNoteRequest request) {
        StringBuilder content = new StringBuilder();
        for (String part : new String[]{InpatientConstants.NOTE_FINGERPRINT_OPERATION, inpatientId,
                request.clinicalNarrative(), request.assessment(), request.examinationFindings(),
                request.treatmentAdjustments()}) {
            content.append(part == null ? "-" : part.length() + ":" + part);
        }
        return SecretTokenUtil.sha256Hex(content.toString());
    }

    // ------------------------------------------------------------------
    // Trace
    // ------------------------------------------------------------------

    /** Only codes are recorded, never the text of the note: the trail is not a second medical record. */
    private void recordNoteAdded(String actorUserId, InpatientProgressNote note, String staffId) {
        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_INPATIENT_NOTE, note.getNoteId(),
                AuditJson.object()
                        .put("inpatientId", note.getInpatientRecord().getInpatientId())
                        .put("doctorId", staffId)
                        .build());
    }

    /** Keeps a trace of a refused request (in its own short transaction); the reason is the error code. */
    private void recordRefusal(String actorUserId, String action, String inpatientId, AppException refusal) {
        String target = inpatientId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? inpatientId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : inpatientId;
        audit.recordRefusal(actorUserId, action, AuditConstants.ENTITY_INPATIENT_NOTE, target,
                AuditJson.object().put("reason", refusal.getCode()).build());
    }
}
