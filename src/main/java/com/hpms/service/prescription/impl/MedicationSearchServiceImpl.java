package com.hpms.service.prescription.impl;

import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.response.prescription.MedicationSuggestionResponse;
import com.hpms.entity.prescription.Medication;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.prescription.MedicationRepository;
import com.hpms.service.prescription.MedicationSearchService;
import com.hpms.util.VietnameseText;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Searches the hospital formulary in memory (UC-PRES-04.2.a, UC-PRES-04.2.b).
 * A hospital formulary is a few thousand rows at most, so it is read from the database once and kept in memory
 * for {@link PrescriptionConstants#CATALOG_REFRESH}; a search then costs an in-memory scan in a few milliseconds,
 * and no database access happens for keystroke autocompletion.
 */
@Service
public class MedicationSearchServiceImpl implements MedicationSearchService {

    private static final int EXACT_CODE = 0;
    private static final int CODE_PREFIX = 1;
    private static final int NAME_PREFIX = 2;
    private static final int INGREDIENT_PREFIX = 3;
    private static final int NAME_WORD_PREFIX = 4;
    private static final int INGREDIENT_WORD_PREFIX = 5;
    private static final int NAME_CONTAINS = 6;
    private static final int INGREDIENT_CONTAINS = 7;
    private static final int NO_MATCH = -1;

    /** A formulary row with the forms it is matched in: lower case, without tone marks. */
    private record Entry(
            MedicationSuggestionResponse suggestion,
            String idForm,
            String codeForm,
            String nameForm,
            String ingredientForm
    ) {}

    private record Match(Entry entry, int matchRank) {}

    private record Snapshot(Instant loadedAt, List<Entry> entries) {}

    private final MedicationRepository repository;
    private final Clock clock;
    private volatile Snapshot snapshot;

    public MedicationSearchServiceImpl(MedicationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    public List<MedicationSuggestionResponse> search(String query, int limit) {
        String normalizedQuery = VietnameseText.toSearchForm(query);
        if (normalizedQuery == null || countLettersAndDigits(normalizedQuery) < PrescriptionConstants.SEARCH_MIN_LENGTH) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, PrescriptionConstants.SEARCH_TOO_SHORT_MESSAGE);
        }
        int maxResults = limit < 1 ? PrescriptionConstants.SEARCH_DEFAULT_LIMIT
                : Math.min(limit, PrescriptionConstants.SEARCH_MAX_LIMIT);

        List<Match> matches = new ArrayList<>();
        for (Entry entry : catalog()) {
            int matchRank = rank(entry, normalizedQuery);
            if (matchRank != NO_MATCH) {
                matches.add(new Match(entry, matchRank));
            }
        }
        return matches.stream()
                .sorted(Comparator.comparingInt(Match::matchRank)
                        .thenComparing(match -> match.entry().nameForm())
                        .thenComparing(match -> match.entry().idForm()))
                .limit(maxResults)
                .map(match -> match.entry().suggestion())
                .toList();
    }

    private static int rank(Entry entry, String normalizedQuery) {
        if (entry.codeForm().equals(normalizedQuery) || entry.idForm().equals(normalizedQuery)) {
            return EXACT_CODE;
        }
        if (entry.codeForm().startsWith(normalizedQuery) || entry.idForm().startsWith(normalizedQuery)) {
            return CODE_PREFIX;
        }
        if (entry.nameForm().startsWith(normalizedQuery)) {
            return NAME_PREFIX;
        }
        if (entry.ingredientForm().startsWith(normalizedQuery)) {
            return INGREDIENT_PREFIX;
        }
        if (entry.nameForm().contains(" " + normalizedQuery)) {
            return NAME_WORD_PREFIX;
        }
        if (entry.ingredientForm().contains(" " + normalizedQuery)) {
            return INGREDIENT_WORD_PREFIX;
        }
        if (entry.nameForm().contains(normalizedQuery)) {
            return NAME_CONTAINS;
        }
        if (entry.ingredientForm().contains(normalizedQuery)) {
            return INGREDIENT_CONTAINS;
        }
        return NO_MATCH;
    }

    private static int countLettersAndDigits(String text) {
        return (int) text.chars().filter(Character::isLetterOrDigit).count();
    }

    private List<Entry> catalog() {
        Snapshot current = snapshot;
        Instant now = clock.instant();
        if (current == null || now.isAfter(current.loadedAt().plus(PrescriptionConstants.CATALOG_REFRESH))) {
            synchronized (this) {
                current = snapshot;
                if (current == null || now.isAfter(current.loadedAt().plus(PrescriptionConstants.CATALOG_REFRESH))) {
                    current = new Snapshot(now, load());
                    snapshot = current;
                }
            }
        }
        return current.entries();
    }

    private List<Entry> load() {
        return repository.findByIsActiveTrue().stream().map(MedicationSearchServiceImpl::toEntry).toList();
    }

    private static Entry toEntry(Medication medication) {
        return new Entry(
                MedicationSuggestionResponse.from(medication),
                lower(medication.getMedicationId()),
                lower(medication.getMedicationCode()),
                orEmpty(VietnameseText.toSearchForm(medication.getCommercialName())),
                orEmpty(VietnameseText.toSearchForm(medication.getActiveIngredient()))
        );
    }

    private static String lower(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }
}
