package com.hpms.dto.response.report;

import com.hpms.enums.AgeGroup;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * UC-REPORT-02: the most frequent diagnoses of the period. {@code percentage} is the share of {@code validCases},
 * the cases with a catalogued ICD-10 code; {@code unmappedCases} are the ones left out for lack of a valid code.
 * {@code gender} and {@code ageGroup} are null when not filtered on.
 */
public record IcdFrequencyReportResponse(
        LocalDate from,
        LocalDate to,
        String gender,
        AgeGroup ageGroup,
        int top,
        Instant generatedAt,
        boolean empty,
        long validCases,
        long unmappedCases,
        List<Item> items
) {

    public record Item(int rank, String icd10Code, String diseaseNameVi, long caseCount, double percentage) {
    }
}
