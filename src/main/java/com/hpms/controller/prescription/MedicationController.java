package com.hpms.controller.prescription;

import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.PrescriptionConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.prescription.MedicationSuggestionResponse;
import com.hpms.service.prescription.MedicationSearchService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The hospital formulary a doctor picks medications from when writing a prescription (UC-PRES-04.2).
 * Accessible by doctors only, and read only: the catalog master data is governed by administrators.
 */
@RestController
@RequestMapping("/api/v1/medications")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class MedicationController {

    private final MedicationSearchService searchService;

    public MedicationController(MedicationSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/search")
    public ResponseEntity<BaseResponse<List<MedicationSuggestionResponse>>> search(
            @RequestParam(name = "q", defaultValue = "") String query,
            @RequestParam(name = "limit", defaultValue = "" + PrescriptionConstants.SEARCH_DEFAULT_LIMIT) int limit
    ) {
        List<MedicationSuggestionResponse> suggestions = searchService.search(query, limit);
        String message = suggestions.isEmpty() ? PrescriptionConstants.SEARCH_NOT_FOUND_MESSAGE
                : PrescriptionConstants.SEARCH_FOUND_MESSAGE;
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(message, suggestions));
    }
}
