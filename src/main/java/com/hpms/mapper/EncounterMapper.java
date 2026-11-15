package com.hpms.mapper;

import com.hpms.dto.response.encounter.AddendumResponse;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.entity.consultation.ClinicalAddendum;
import com.hpms.entity.consultation.ClinicalEncounter;

/**
 * Maps encounter entities to response records so no entity leaves the service layer.
 */
public final class EncounterMapper {

    private EncounterMapper() {
    }

    public static SignedEncounterResponse toSigned(ClinicalEncounter encounter) {
        return new SignedEncounterResponse(
                encounter.getEncounterId(),
                encounter.getStatus(),
                Boolean.TRUE.equals(encounter.getIsLocked()),
                encounter.getTreatmentConclusion(),
                encounter.getCompletionTime(),
                encounter.getLockedBy() == null ? null : encounter.getLockedBy().getStaffId());
    }

    public static AddendumResponse toAddendum(ClinicalAddendum addendum) {
        return new AddendumResponse(
                addendum.getAddendumId(),
                addendum.getEncounter().getEncounterId(),
                addendum.getAddendumContent(),
                addendum.getReasonForAddendum(),
                addendum.getCreatedAt(),
                addendum.getCreatedByDoctor().getStaffId(),
                addendum.getCreatedByDoctor().getFullName(),
                Boolean.TRUE.equals(addendum.getIsLocked()));
    }
}
