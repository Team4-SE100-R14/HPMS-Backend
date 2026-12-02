package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.Icd10SuggestionResponse;

import java.util.List;

/**
 * Lookup in the ICD-10 catalog. A reference tool only: it matches what the doctor typed against codes and names, and
 * never proposes a disease from symptoms or any other data.
 */
public interface Icd10SearchService {

    /**
     * Codes and names that match the text, the best match first: an exact code, a code that starts with the text, a
     * name that starts with it, a word of a name that starts with it, then a name (Vietnamese or English) that
     * contains it. Case and tone marks do not matter: {@code tang huyet ap} finds {@code Tăng huyết áp}.
     *
     * @param limit how many to return at most; a value below 1 means the default, one above the maximum means the maximum
     * @return the matches, empty when nothing in the catalog matches
     * @throws com.hpms.exception.AppException {@code SYS_006} when the text has fewer than two letters or digits
     */
    List<Icd10SuggestionResponse> search(String query, int limit);
}
