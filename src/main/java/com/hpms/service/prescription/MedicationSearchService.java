package com.hpms.service.prescription;

import com.hpms.dto.response.prescription.MedicationSuggestionResponse;
import com.hpms.exception.AppException;

import java.util.List;

/**
 * Lookup in the hospital formulary (UC-PRES-04.2.a, UC-PRES-04.2.b):
 * the medications that may be prescribed, by brand name or active ingredient.
 */
public interface MedicationSearchService {

    /**
     * The medications in use whose code, brand name or active ingredient matches the text, the best match first: an exact
     * code, a code that starts with it, a name or an ingredient that starts with it, a word of one that starts with it,
     * then one that contains it. Case and tone marks do not matter. A medication taken out of use is not offered.
     *
     * @param query the search text
     * @param limit how many to return at most; a value below 1 means the default, one above the maximum means the maximum
     * @return the matches, empty when nothing in the formulary matches
     * @throws AppException {@code SYS_006} when the text has fewer than two letters or digits
     */
    List<MedicationSuggestionResponse> search(String query, int limit);
}
