package com.hpms.service.encounter.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.encounter.MyEncounterResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.MyEncounterService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
public class MyEncounterServiceImpl implements MyEncounterService {

    private final ClinicalEncounterRepository encounterRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public MyEncounterServiceImpl(ClinicalEncounterRepository encounterRepository,
                                  EncounterAccessPolicy accessPolicy,
                                  AccountAuditRecorder audit,
                                  Clock clock) {
        this.encounterRepository = encounterRepository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public List<MyEncounterResponse> listOpen(Caller caller) {
        String staffId = accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
        LocalDate hospitalToday = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();

        // the statuses a doctor reads are the ones the access policy allows, so the list and the screens agree
        List<MyEncounterResponse> mine = encounterRepository
                .findOpenOfDoctor(staffId, EncounterAccessPolicy.READABLE_STATUSES).stream()
                .map(row -> MyEncounterResponse.fromRow(row, hospitalToday))
                .toList();

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_MY_ENCOUNTERS, null,
                AuditJson.object().put("resultCount", String.valueOf(mine.size())).build());
        return mine;
    }
}
