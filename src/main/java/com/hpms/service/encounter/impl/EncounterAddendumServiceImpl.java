package com.hpms.service.encounter.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.response.encounter.AddendumResponse;
import com.hpms.entity.consultation.ClinicalAddendum;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.mapper.EncounterMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalAddendumRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.AddendumOutcome;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterAddendumService;
import com.hpms.service.encounter.EncounterRefusal;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.SecretTokenUtil;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Adds addenda to a locked encounter.
 *
 * <p><b>Transaction.</b> Only the write is transactional: the checks that need the encounter, the code, the insert and
 * its audit entry. Resolving the caller, looking for an earlier request with the same key and recording a refusal are
 * outside it. The yearly addendum counter is taken last, as late as possible, because its row stays locked until the
 * transaction ends and every addendum of the year queues on it.
 *
 * <p><b>Isolation</b> is READ COMMITTED. No row lock on the encounter is needed: a locked encounter never unlocks (a
 * database trigger forbids it), so "is locked" cannot change between the check and the insert, and a trigger on the
 * insert checks it again FOR SHARE.
 *
 * <p><b>Idempotency.</b> The client sends an {@code Idempotency-Key}. A request with a key already used by the same
 * doctor on the same encounter returns the first addendum instead of adding another, and a different content under
 * the same key is refused. Two identical requests arriving at once are separated by the unique index on
 * (encounter, author, key): the loser's insert fails, its transaction rolls back (and with it its counter number),
 * and it answers like a retry.
 */
@Service
public class EncounterAddendumServiceImpl implements EncounterAddendumService {

    private static final String REFUSAL_NO_ACCESS = "NO_ACCESS_TO_ENCOUNTER";
    private static final String REFUSAL_NOT_LOCKED = "ENCOUNTER_NOT_LOCKED";
    private static final Pattern KEY_FORMAT = Pattern.compile(ClinicalConstants.IDEMPOTENCY_KEY_PATTERN);

    private final ClinicalEncounterRepository encounterRepository;
    private final ClinicalAddendumRepository addendumRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterAddendumServiceImpl(ClinicalEncounterRepository encounterRepository,
                                        ClinicalAddendumRepository addendumRepository,
                                        MedicalStaffRepository medicalStaffRepository,
                                        EncounterAccessPolicy accessPolicy,
                                        CodeGenerator codeGenerator,
                                        AccountAuditRecorder audit,
                                        Clock clock,
                                        PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.addendumRepository = addendumRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public AddendumOutcome add(String encounterId, AddendumRequest request, String idempotencyKey,
                               String actorUserId) {
        if (idempotencyKey == null || !KEY_FORMAT.matcher(idempotencyKey).matches()) {
            throw new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        String fingerprint = SecretTokenUtil.sha256Hex(
                request.content().length() + ":" + request.content() + request.reason());

        // a retry of a request that already succeeded: answer from what exists, without a transaction or a number
        Optional<AddendumOutcome> earlier = replay(encounterId, staffId, idempotencyKey, fingerprint);
        if (earlier.isPresent()) {
            return earlier.get();
        }

        try {
            AddendumResponse created = transaction.execute(status ->
                    insert(encounterId, request, idempotencyKey, fingerprint, actorUserId, staffId));
            return new AddendumOutcome(created, false);
        } catch (EncounterRefusal refusal) {
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_ADDENDUM, encounterId,
                    AuditJson.object().put("reason", refusal.reason()).build());
            throw new AppException(refusal.error());
        } catch (DataIntegrityViolationException e) {
            // the same request raced with this one and its insert won; anything else is a real error
            return replay(encounterId, staffId, idempotencyKey, fingerprint)
                    .orElseThrow(() -> new AppException(SystemErrorCode.DATABASE_ERROR, e));
        }
    }

    private AddendumResponse insert(String encounterId, AddendumRequest request, String idempotencyKey,
                                    String fingerprint, String actorUserId, String staffId) {
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        if (!accessPolicy.mayManageAddenda(staffId, encounter)) {
            throw new EncounterRefusal(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED, REFUSAL_NO_ACCESS);
        }
        // only a completed encounter takes an addendum; a lock and a status always go together (a CHECK in the database)
        if (!EncounterStatus.COMPLETED.is(encounter.getStatus()) || !Boolean.TRUE.equals(encounter.getIsLocked())) {
            throw new EncounterRefusal(ClinicalErrorCode.ENCOUNTER_NOT_LOCKED, REFUSAL_NOT_LOCKED);
        }

        // the encounter is only read here: an addendum never unlocks or alters what was signed
        ClinicalAddendum addendum = addendumRepository.saveAndFlush(ClinicalAddendum.builder()
                .addendumId(codeGenerator.next(ClinicalConstants.ADDENDUM_CODE_PREFIX))
                .encounter(encounter)
                .addendumContent(request.content())
                .reasonForAddendum(request.reason())
                .createdByDoctor(medicalStaffRepository.getReferenceById(staffId))
                .createdAt(clock.instant())
                .isLocked(true)
                .idempotencyKey(idempotencyKey)
                .requestFingerprint(fingerprint)
                .build());

        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_ADDENDUM,
                addendum.getAddendumId(), AuditJson.object().put("encounterId", encounterId).build());
        return EncounterMapper.toAddendum(addendum);
    }

    /** The addendum an earlier request with this key created, as a replay; refuses a key reused for other content. */
    private Optional<AddendumOutcome> replay(String encounterId, String staffId, String key, String fingerprint) {
        if (staffId == null) {
            return Optional.empty();
        }
        return addendumRepository.findByIdempotencyKey(encounterId, staffId, key).map(existing -> {
            if (!fingerprint.equals(existing.getRequestFingerprint())) {
                throw new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return new AddendumOutcome(EncounterMapper.toAddendum(existing), true);
        });
    }

    // a read-only transaction here only so the access policy can read the encounter's lazy patient and doctor
    @Override
    @Transactional(readOnly = true)
    public List<AddendumResponse> list(String encounterId, String actorUserId) {
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        if (!accessPolicy.mayManageAddenda(staffId, encounter)) {
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ADDENDUM, encounterId,
                    AuditJson.object().put("reason", REFUSAL_NO_ACCESS).build());
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        return addendumRepository.findByEncounterOrdered(encounterId).stream()
                .map(EncounterMapper::toAddendum)
                .toList();
    }
}
