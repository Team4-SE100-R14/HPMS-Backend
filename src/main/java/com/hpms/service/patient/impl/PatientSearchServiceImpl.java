package com.hpms.service.patient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.patient.SearchPatientRequest;
import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.enums.PatientSearchCriterion;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.patient.PatientDetailRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.patient.PatientSearchRow;
import com.hpms.service.patient.PatientSearchService;
import com.hpms.service.patient.cache.PatientDetailCache;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.AuditJson;
import com.hpms.util.SqlLikeUtil;
import com.hpms.util.TextUtil;
import com.hpms.util.VietnameseText;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class PatientSearchServiceImpl implements PatientSearchService {

    private static final Pageable LIMIT = PageRequest.of(0, PatientConstants.MAX_SEARCH_RESULTS);

    private final PatientRepository patientRepository;
    private final PiiProtector protector;
    private final AccountAuditRecorder audit;
    private final PatientDetailCache detailCache;

    public PatientSearchServiceImpl(PatientRepository patientRepository, PiiProtector protector,
                                    AccountAuditRecorder audit, PatientDetailCache detailCache) {
        this.patientRepository = patientRepository;
        this.protector = protector;
        this.audit = audit;
        this.detailCache = detailCache;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a lookup whose audit entry
     * cannot be saved must not return any data.
     */
    @Override
    @Transactional
    public List<PatientSummaryResponse> search(SearchPatientRequest request, String actorUserId) {
        String citizenId = TextUtil.blankToNull(request.citizenId());
        String phoneNumber = TextUtil.blankToNull(request.phoneNumber());
        String fullName = TextUtil.collapseWhitespace(request.fullName());
        LocalDate dateOfBirth = request.dateOfBirth();

        PatientSearchCriterion criterion = criterionOf(citizenId, phoneNumber, fullName, dateOfBirth);
        if (criterion == PatientSearchCriterion.INVALID) {
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_SEARCH, null,
                    AuditJson.object().put("criterion", criterion.name()).build());
            throw new AppException(PatientErrorCode.SEARCH_CRITERIA_INVALID);
        }

        List<PatientSearchRow> rows = switch (criterion) {
            case CITIZEN_ID -> patientRepository.searchByCitizenIdHash(
                    protector.searchHash(PiiField.CITIZEN_ID, citizenId), LIMIT);
            case PHONE_NUMBER -> patientRepository.searchByPhoneNumberHash(
                    protector.searchHash(PiiField.PHONE_NUMBER, phoneNumber), LIMIT);
            case NAME_AND_BIRTH_DATE -> patientRepository.searchByNameAndBirthDate(
                    likePattern(fullName), dateOfBirth, LIMIT);
            case INVALID -> throw new IllegalStateException("Handled above");
        };

        audit.record(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_SEARCH, null,
                AuditJson.object()
                        .put("criterion", criterion.name())
                        .put("resultCount", String.valueOf(rows.size()))
                        .build());
        return rows.stream().map(this::toResponse).toList();
    }

    /** Not read-only for the same reason as {@link #search}: the audit entry is written in this transaction. */
    @Override
    @Transactional
    public PatientDetailResponse getDetail(String patientId, String actorUserId) {
        String auditTarget = patientId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? patientId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : patientId;

        PatientDetailResponse cached = detailCache.get(patientId).orElse(null);
        PatientDetailResponse detail = cached != null ? cached : loadAndCache(patientId, actorUserId, auditTarget);

        audit.record(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT, auditTarget,
                AuditJson.object().put("source", cached != null ? "cache" : "database").build());
        return detail;
    }

    private PatientDetailResponse loadAndCache(String patientId, String actorUserId, String auditTarget) {
        PatientDetailRow row = patientRepository.findDetailByPatientId(patientId).orElse(null);
        if (row == null) {
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT, auditTarget,
                    AuditJson.object().put("reason", "not_found").build());
            throw new AppException(PatientErrorCode.PATIENT_NOT_FOUND);
        }
        PatientDetailResponse detail = row.temporary() ? temporaryDetail(row) : new PatientDetailResponse(
                row.patientId(), row.healthRecordId(), row.fullName(), false, row.dateOfBirth(), row.gender(),
                protector.maskedView(PiiField.CITIZEN_ID, row.citizenId()),
                protector.maskedView(PiiField.PHONE_NUMBER, row.phoneNumber()),
                row.emergencyContactName(),
                protector.maskedView(PiiField.EMERGENCY_CONTACT_PHONE, row.emergencyContactPhone()),
                row.registrationDate());
        detailCache.put(detail);
        return detail;
    }

    /** A patient still waiting for an identity: only what is real is shown. */
    private static PatientDetailResponse temporaryDetail(PatientDetailRow row) {
        return new PatientDetailResponse(row.patientId(), row.healthRecordId(), row.fullName(), true,
                null, null, null, null, null, null, row.registrationDate());
    }

    private static PatientSearchCriterion criterionOf(String citizenId, String phoneNumber,
                                                      String fullName, LocalDate dateOfBirth) {
        boolean byName = fullName != null || dateOfBirth != null;
        int supplied = (citizenId != null ? 1 : 0) + (phoneNumber != null ? 1 : 0) + (byName ? 1 : 0);
        if (supplied != 1) {
            return PatientSearchCriterion.INVALID;
        }
        if (citizenId != null) {
            return PatientSearchCriterion.CITIZEN_ID;
        }
        if (phoneNumber != null) {
            return PatientSearchCriterion.PHONE_NUMBER;
        }
        // A name needs the date of birth and the other way round
        return fullName != null && dateOfBirth != null
                ? PatientSearchCriterion.NAME_AND_BIRTH_DATE
                : PatientSearchCriterion.INVALID;
    }

    /** The name in its accent-free search form as a {@code LIKE} pattern, with typed wildcards made literal. */
    private static String likePattern(String name) {
        return SqlLikeUtil.containsPattern(VietnameseText.toSearchForm(name), PatientConstants.LIKE_ESCAPE);
    }

    private PatientSummaryResponse toResponse(PatientSearchRow row) {
        return new PatientSummaryResponse(row.patientId(), row.healthRecordId(), row.fullName(), row.dateOfBirth(),
                row.gender(), protector.maskedView(PiiField.CITIZEN_ID, row.citizenId()),
                protector.maskedView(PiiField.PHONE_NUMBER, row.phoneNumber()), row.registrationDate());
    }
}
