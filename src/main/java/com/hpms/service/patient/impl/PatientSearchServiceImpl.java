package com.hpms.service.patient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.dto.request.patient.SearchPatientRequest;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import com.hpms.enums.PatientSearchCriterion;
import com.hpms.enums.PiiField;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.patient.PatientSearchRow;
import com.hpms.service.patient.PatientSearchService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.util.AuditJson;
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

    public PatientSearchServiceImpl(PatientRepository patientRepository, PiiProtector protector,
                                    AccountAuditRecorder audit) {
        this.patientRepository = patientRepository;
        this.protector = protector;
        this.audit = audit;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a lookup whose audit entry
     * cannot be saved must not return any data.
     */
    @Override
    @Transactional
    public List<PatientSummaryResponse> search(SearchPatientRequest request, String actorUserId) {
        String citizenId = blankToNull(request.citizenId());
        String phoneNumber = blankToNull(request.phoneNumber());
        String fullName = normalizeName(request.fullName());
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
        return rows.stream().map(PatientSearchServiceImpl::toResponse).toList();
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

    /**
     * {@code %name%} in the accent-free search form, with the user's own {@code %}, {@code _} and escape
     * characters made literal.
     */
    private static String likePattern(String name) {
        char escape = PatientConstants.LIKE_ESCAPE;
        String literal = VietnameseText.toSearchForm(name)
                .replace(String.valueOf(escape), "" + escape + escape)
                .replace("%", "" + escape + "%")
                .replace("_", "" + escape + "_");
        return "%" + literal + "%";
    }

    private static String normalizeName(String name) {
        String value = blankToNull(name);
        return value == null ? null : value.replaceAll("\\s+", " ");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static PatientSummaryResponse toResponse(PatientSearchRow row) {
        return new PatientSummaryResponse(row.patientId(), row.healthRecordId(), row.fullName(), row.dateOfBirth(),
                row.gender(), row.citizenIdMasked(), row.phoneNumberMasked(), row.registrationDate());
    }
}
