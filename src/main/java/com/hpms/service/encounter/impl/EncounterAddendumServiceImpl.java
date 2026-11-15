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
import com.hpms.mapper.EncounterMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalAddendumRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterAddendumService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class EncounterAddendumServiceImpl implements EncounterAddendumService {

    private static final String REFUSAL_NO_ACCESS = "NO_ACCESS_TO_ENCOUNTER";
    private static final String REFUSAL_NOT_LOCKED = "ENCOUNTER_NOT_LOCKED";

    private final ClinicalEncounterRepository encounterRepository;
    private final ClinicalAddendumRepository addendumRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public EncounterAddendumServiceImpl(ClinicalEncounterRepository encounterRepository,
                                        ClinicalAddendumRepository addendumRepository,
                                        MedicalStaffRepository medicalStaffRepository,
                                        EncounterAccessPolicy accessPolicy,
                                        CodeGenerator codeGenerator,
                                        AccountAuditRecorder audit,
                                        Clock clock) {
        this.encounterRepository = encounterRepository;
        this.addendumRepository = addendumRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public AddendumResponse add(String encounterId, AddendumRequest request, String actorUserId) {
        ClinicalEncounter encounter = requireEncounter(encounterId);
        String staffId = requireAccess(encounter, actorUserId, AuditConstants.ACTION_ADD);

        if (!EncounterStatus.COMPLETED.is(encounter.getStatus()) || !Boolean.TRUE.equals(encounter.getIsLocked())) {
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_ADDENDUM, encounterId,
                    AuditJson.object().put("reason", REFUSAL_NOT_LOCKED).build());
            throw new AppException(ClinicalErrorCode.ENCOUNTER_NOT_LOCKED);
        }

        // the encounter is only read here: an addendum never unlocks or alters what was signed
        ClinicalAddendum addendum = addendumRepository.save(ClinicalAddendum.builder()
                .addendumId(codeGenerator.next(ClinicalConstants.ADDENDUM_CODE_PREFIX))
                .encounter(encounter)
                .addendumContent(request.content())
                .reasonForAddendum(request.reason())
                .createdByDoctor(medicalStaffRepository.getReferenceById(staffId))
                .createdAt(clock.instant())
                .isLocked(true)
                .build());

        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_ADDENDUM,
                addendum.getAddendumId(), AuditJson.object().put("encounterId", encounterId).build());
        return EncounterMapper.toAddendum(addendum);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AddendumResponse> list(String encounterId, String actorUserId) {
        ClinicalEncounter encounter = requireEncounter(encounterId);
        requireAccess(encounter, actorUserId, AuditConstants.ACTION_VIEW);
        return addendumRepository.findByEncounterOrdered(encounterId).stream()
                .map(EncounterMapper::toAddendum)
                .toList();
    }

    private ClinicalEncounter requireEncounter(String encounterId) {
        return encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
    }

    /** @return the caller's staff code; refuses, keeping a trace, when the caller has no access to the encounter */
    private String requireAccess(ClinicalEncounter encounter, String actorUserId, String action) {
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        if (!accessPolicy.mayManageAddenda(staffId, encounter)) {
            audit.recordRefusal(actorUserId, action, AuditConstants.ENTITY_ADDENDUM, encounter.getEncounterId(),
                    AuditJson.object().put("reason", REFUSAL_NO_ACCESS).build());
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        return staffId;
    }
}
