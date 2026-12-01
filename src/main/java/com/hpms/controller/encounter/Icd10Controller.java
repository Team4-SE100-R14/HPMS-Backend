package com.hpms.controller.encounter;

import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.Icd10Constants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.encounter.Icd10SuggestionResponse;
import com.hpms.service.encounter.Icd10SearchService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The ICD-10 lookup behind the diagnosis fields of an examination (UC-EXAM-02, REQ-EXAM-04). Doctors only. It is a
 * reference tool: it answers from what the doctor typed and never suggests a disease from symptoms.
 */
@RestController
@RequestMapping("/api/v1/icd10")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class Icd10Controller {

    private final Icd10SearchService searchService;

    public Icd10Controller(Icd10SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/search")
    public ResponseEntity<BaseResponse<List<Icd10SuggestionResponse>>> search(
            @RequestParam(name = "q", defaultValue = "") String query,
            @RequestParam(name = "limit", defaultValue = "" + Icd10Constants.DEFAULT_LIMIT) int limit) {
        List<Icd10SuggestionResponse> suggestions = searchService.search(query, limit);
        String message = suggestions.isEmpty() ? Icd10Constants.NOT_FOUND_MESSAGE : Icd10Constants.FOUND_MESSAGE;
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(message, suggestions));
    }
}
