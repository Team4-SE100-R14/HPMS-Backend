package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class EncounterQueueServiceImpl implements EncounterQueueService {

    /** The queues of the reception, in the order a receptionist sees them. */
    private static final List<String> RECEPTION_QUEUES =
            List.of(EncounterConstants.DEPARTMENT_EMERGENCY, EncounterConstants.DEPARTMENT_OUTPATIENT);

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
    public Page<QueueItemResponse> list(QueueViewer viewer, String departmentCode, Pageable pageable) {
        Set<String> visible = visibleQueues(viewer);
        Set<String> wanted = new LinkedHashSet<>(visible);
        if (departmentCode != null) {
            if (!visible.contains(departmentCode)) {
                audit.recordRefusal(viewer.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER_QUEUE,
                        null, AuditJson.object().put("departmentCode", departmentCode).build());
                throw new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN);
            }
            wanted = Set.of(departmentCode);
        }
        if (wanted.isEmpty()) {
            return Page.empty(pageable);
        }

        LocalDate today = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        Page<QueueItemResponse> page = encounterRepository
                .findQueue(wanted, today, EncounterStatus.WAITING.name(), pageable)
                .map(QueueItemResponse::from);

        audit.record(viewer.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_ENCOUNTER_QUEUE, null,
                AuditJson.object()
                        .put("departments", wanted)
                        .put("resultCount", String.valueOf(page.getNumberOfElements()))
                        .build());
        return page;
    }

    /** A receptionist sees every reception queue; a nurse or a doctor only the ones their token names. */
    private static Set<String> visibleQueues(QueueViewer viewer) {
        if (Role.RECEPTIONIST.is(viewer.role())) {
            return new LinkedHashSet<>(RECEPTION_QUEUES);
        }
        if (Role.NURSE.is(viewer.role()) || Role.DOCTOR.is(viewer.role())) {
            Set<String> own = new LinkedHashSet<>();
            for (String queue : RECEPTION_QUEUES) {
                if (viewer.departmentIds() != null && viewer.departmentIds().contains(queue)) {
                    own.add(queue);
                }
            }
            return own;
        }
        throw new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN);
    }
}
