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

/**
 * Management of open patient encounters assigned to the authenticated doctor (UC-EXAM-02, REQ-EXAM-01):
 * <ul>
 *   <li>Allows a doctor to inspect all patient visits they currently have open during their hospital shift:
 *     <ul>
 *       <li>{@code IN_PROGRESS}: Patient is actively being examined in the consultation room.</li>
 *       <li>{@code AWAITING_LAB}: Patient temporarily left the room for paraclinical testing / diagnostic imaging.</li>
 *     </ul>
 *   </li>
 *   <li>Enables the doctor to immediately reopen an encounter when paraclinical test results become available.</li>
 * </ul>
 */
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
     * Lists all open visits belonging to the authenticated doctor:
     * <ul>
     *   <li>Requires the caller to have an active medical staff profile ({@code ENC_009}).</li>
     *   <li>Logs an audit event recording the number of returned encounters within the same transaction.</li>
     * </ul>
     */
    @Override
    @Transactional
    public List<MyEncounterResponse> listOpen(Caller caller) {
        String staffId = accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
        LocalDate hospitalToday = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();

        // Filters visits by statuses readable by the examining doctor (IN_PROGRESS, AWAITING_LAB)
        List<MyEncounterResponse> openEncounters = encounterRepository
                .findOpenOfDoctor(staffId, EncounterAccessPolicy.READABLE_STATUSES).stream()
                .map(row -> MyEncounterResponse.fromRow(row, hospitalToday))
                .toList();

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_MY_ENCOUNTERS, null,
                AuditJson.object().put("resultCount", String.valueOf(openEncounters.size())).build());
        return openEncounters;
    }
}
