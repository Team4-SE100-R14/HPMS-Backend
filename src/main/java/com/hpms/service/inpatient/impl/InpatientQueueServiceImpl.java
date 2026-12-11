package com.hpms.service.inpatient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.inpatient.InpatientQueueItemResponse;
import com.hpms.enums.InpatientStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.mapper.InpatientMapper;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.InpatientQueueService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

@Service
public class InpatientQueueServiceImpl implements InpatientQueueService {

    private final InpatientRecordRepository inpatientRepository;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public InpatientQueueServiceImpl(InpatientRecordRepository inpatientRepository, AccountAuditRecorder audit,
                                     Clock clock) {
        this.inpatientRepository = inpatientRepository;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data. The entry holds the departments and the number of rows, never a patient.
     */
    @Override
    @Transactional
    public Page<InpatientQueueItemResponse> listWaitingQueue(Caller caller, String onlyDepartmentCode,
                                                             Pageable pageable) {
        Set<String> departmentsToList = departmentsToList(caller, onlyDepartmentCode);
        if (departmentsToList.isEmpty()) {
            return Page.empty(pageable);
        }

        Instant now = clock.instant();
        Page<InpatientQueueItemResponse> waiting = inpatientRepository
                .findQueueRows(departmentsToList, InpatientStatus.INITIALIZED.name(), pageable)
                .map(row -> InpatientMapper.toQueueItem(row, now));

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_INPATIENT_QUEUE, null,
                AuditJson.object()
                        .put("departments", departmentsToList)
                        .put("resultCount", String.valueOf(waiting.getNumberOfElements()))
                        .build());
        return waiting;
    }

    /** The departments of the caller, or the one asked for when it is one of them; any other is refused and traced. */
    private Set<String> departmentsToList(Caller caller, String onlyDepartmentCode) {
        Set<String> ownDepartments = caller.departmentCodes() == null
                ? Set.of() : new LinkedHashSet<>(caller.departmentCodes());
        if (onlyDepartmentCode == null) {
            return ownDepartments;
        }
        if (!ownDepartments.contains(onlyDepartmentCode)) {
            audit.recordRefusal(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_INPATIENT_QUEUE,
                    null, AuditJson.object().put("departmentCode", onlyDepartmentCode).build());
            throw new AppException(EncounterErrorCode.QUEUE_DEPARTMENT_FORBIDDEN);
        }
        return Set.of(onlyDepartmentCode);
    }
}
