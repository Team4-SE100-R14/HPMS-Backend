package com.hpms.service.encounter.impl;

import com.hpms.constant.Icd10Constants;
import com.hpms.dto.response.encounter.Icd10SuggestionResponse;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.service.encounter.Icd10SearchService;
import com.hpms.util.VietnameseText;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * In-memory search service for the ICD-10 diagnostic disease catalog
 * (UC-EXAM-02, REQ-EXAM-04):
 * <ul>
 * <li>Powers real-time autocompletion suggestions as a doctor types preliminary
 * or final diagnoses.</li>
 * <li>The active catalog comprises several hundred rows, loaded once from the
 * database and cached in memory
 * for {@link Icd10Constants#CATALOG_REFRESH} (1 hour) to ensure sub-millisecond
 * lookups (< 500 ms SLA) without
 * hitting the database on every keystroke.</li>
 * <li>Supports diacritic-insensitive Vietnamese search, case-insensitive ICD-10
 * code matching, and English names.</li>
 * </ul>
 */
@Service
public class Icd10SearchServiceImpl implements Icd10SearchService {

    private static final int EXACT_CODE = 0;
    private static final int CODE_PREFIX = 1;
    private static final int NAME_PREFIX = 2;
    private static final int NAME_WORD_PREFIX = 3;
    private static final int NAME_CONTAINS = 4;
    private static final int ENGLISH_NAME_CONTAINS = 5;
    private static final int NO_MATCH = -1;

    /**
     * A catalog entry with normalized searchable forms (lowercase, without tone
     * marks).
     */
    private record Entry(Icd10SuggestionResponse suggestion, String codeForm, String nameForm, String englishForm) {
    }

    private record Match(Entry entry, int rank) {
    }

    private record Snapshot(Instant loadedAt, List<Entry> entries) {
    }

    private final Icd10DiagnosisRepository repository;
    private final Clock clock;
    private volatile Snapshot snapshot;

    public Icd10SearchServiceImpl(Icd10DiagnosisRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * Searches for ICD-10 suggestions matching the doctor's query:
     * <ul>
     * <li>Enforces a minimum of 2 alphanumeric characters.</li>
     * <li>Results are ranked by relevance (exact code > prefix > word match) and
     * sorted by ICD-10 code.</li>
     * </ul>
     */
    @Override
    public List<Icd10SuggestionResponse> search(String query, int limit) {
        String normalizedQuery = VietnameseText.toSearchForm(query);
        if (normalizedQuery == null || countLettersAndDigits(normalizedQuery) < Icd10Constants.MIN_QUERY_LENGTH) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, Icd10Constants.QUERY_TOO_SHORT_MESSAGE);
        }
        int maxResults = limit < 1 ? Icd10Constants.DEFAULT_LIMIT : Math.min(limit, Icd10Constants.MAX_LIMIT);

        List<Match> matches = new ArrayList<>();
        for (Entry entry : catalog()) {
            int matchRank = rank(entry, normalizedQuery);
            if (matchRank != NO_MATCH) {
                matches.add(new Match(entry, matchRank));
            }
        }
        return matches.stream()
                .sorted(Comparator.comparingInt(Match::rank).thenComparing(match -> match.entry().codeForm()))
                .limit(maxResults)
                .map(match -> match.entry().suggestion())
                .toList();
    }

    /**
     * Ranks match relevance: exact code > code prefix > name prefix > word prefix >
     * substring > English name.
     */
    private static int rank(Entry entry, String searchForm) {
        if (entry.codeForm().equals(searchForm)) {
            return EXACT_CODE;
        }
        if (entry.codeForm().startsWith(searchForm)) {
            return CODE_PREFIX;
        }
        if (entry.nameForm().startsWith(searchForm)) {
            return NAME_PREFIX;
        }
        if (entry.nameForm().contains(" " + searchForm)) {
            return NAME_WORD_PREFIX;
        }
        if (entry.nameForm().contains(searchForm)) {
            return NAME_CONTAINS;
        }
        if (entry.englishForm().contains(searchForm)) {
            return ENGLISH_NAME_CONTAINS;
        }
        return NO_MATCH;
    }

    private static int countLettersAndDigits(String text) {
        return (int) text.chars().filter(Character::isLetterOrDigit).count();
    }

    /**
     * Retrieves the cached in-memory catalog snapshot, refreshing it when the TTL
     * expires.
     */
    private List<Entry> catalog() {
        Snapshot current = snapshot;
        Instant now = clock.instant();
        if (current == null || now.isAfter(current.loadedAt().plus(Icd10Constants.CATALOG_REFRESH))) {
            synchronized (this) {
                current = snapshot;
                if (current == null || now.isAfter(current.loadedAt().plus(Icd10Constants.CATALOG_REFRESH))) {
                    current = new Snapshot(now, load());
                    snapshot = current;
                }
            }
        }
        return current.entries();
    }

    private List<Entry> load() {
        return repository.findByIsActiveTrue().stream().map(Icd10SearchServiceImpl::toEntry).toList();
    }

    private static Entry toEntry(Icd10Diagnosis row) {
        return new Entry(
                Icd10SuggestionResponse.from(row),
                row.getIcd10Code().toLowerCase(Locale.ROOT),
                orEmpty(VietnameseText.toSearchForm(row.getDiseaseNameVi())),
                orEmpty(VietnameseText.toSearchForm(row.getDiseaseNameEn())));
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }
}
