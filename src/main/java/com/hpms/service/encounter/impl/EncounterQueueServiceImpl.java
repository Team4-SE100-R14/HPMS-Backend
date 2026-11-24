package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.enums.EncounterStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.ReceptionQueues;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

@Service
public class EncounterQueueServiceImpl implements EncounterQueueService {

    private final ClinicalEncounterRepository encounterRepository;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public EncounterQueueServiceImpl(ClinicalEncounterRepository encounterRepository, AccountAuditRecorder audit,
                                     Clock clock) {
        this.encounterRepository = encounterRepository;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public Page<QueueItemResponse> listWaitingQueueItems(Caller caller, String onlyDepartmentCode, Pageable pageable) {
        Set<String> readableDepartmentCodes = ReceptionQueues.departmentCodesReadableBy(caller);
        Set<String> departmentCodesToQuery = new LinkedHashSet<>(readableDepartmentCodes);
        if (onlyDepartmentCode != null) {
            if (!readableDepartmentCodes.contains(onlyDepartmentCode)) {
                audit.recordRefusal(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER_QUEUE,
                        null, AuditJson.object().put("departmentCode", onlyDepartmentCode).build());
                throw new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN);
            }
            departmentCodesToQuery = Set.of(onlyDepartmentCode);
        }
        if (departmentCodesToQuery.isEmpty()) {
            return Page.empty(pageable);
        }

        LocalDate hospitalToday = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        Page<QueueItemResponse> page = encounterRepository
                .findQueueRows(departmentCodesToQuery, EncounterStatus.WAITING.name(), pageable)
                .map(row -> QueueItemResponse.fromRow(row, hospitalToday));

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER_QUEUE, null,
                AuditJson.object()
                        .put("departments", departmentCodesToQuery)
                        .put("resultCount", String.valueOf(page.getNumberOfElements()))
                        .build());
        return page;
    }
}
