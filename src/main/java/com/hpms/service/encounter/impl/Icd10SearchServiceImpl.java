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
 * Searches the catalog in memory. The catalog is a few hundred rows, so it is read from the database once and kept
 * for {@link Icd10Constants#CATALOG_REFRESH}; a search then costs a pass over the list, a few milliseconds, far
 * inside the 500 ms a doctor typing expects. No database access happens for a keystroke.
 *
 * <p>A code that was taken out of use may still be offered until the next refresh. That is harmless: saving a
 * diagnosis checks the code against the database itself.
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

    /** A catalog row with the forms it is matched in: lower case, without tone marks. */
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

    @Override
    public List<Icd10SuggestionResponse> search(String query, int limit) {
        String form = VietnameseText.toSearchForm(query);
        if (form == null || lettersAndDigits(form) < Icd10Constants.MIN_QUERY_LENGTH) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, Icd10Constants.QUERY_TOO_SHORT_MESSAGE);
        }
        int max = limit < 1 ? Icd10Constants.DEFAULT_LIMIT : Math.min(limit, Icd10Constants.MAX_LIMIT);

        List<Match> matches = new ArrayList<>();
        for (Entry entry : catalog()) {
            int rank = rank(entry, form);
            if (rank != NO_MATCH) {
                matches.add(new Match(entry, rank));
            }
        }
        return matches.stream()
                .sorted(Comparator.comparingInt(Match::rank).thenComparing(match -> match.entry().codeForm()))
                .limit(max)
                .map(match -> match.entry().suggestion())
                .toList();
    }

    private static int rank(Entry entry, String form) {
        if (entry.codeForm().equals(form)) {
            return EXACT_CODE;
        }
        if (entry.codeForm().startsWith(form)) {
            return CODE_PREFIX;
        }
        if (entry.nameForm().startsWith(form)) {
            return NAME_PREFIX;
        }
        if (entry.nameForm().contains(" " + form)) {
            return NAME_WORD_PREFIX;
        }
        if (entry.nameForm().contains(form)) {
            return NAME_CONTAINS;
        }
        if (entry.englishForm().contains(form)) {
            return ENGLISH_NAME_CONTAINS;
        }
        return NO_MATCH;
    }

    private static int lettersAndDigits(String text) {
        return (int) text.chars().filter(Character::isLetterOrDigit).count();
    }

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
                new Icd10SuggestionResponse(row.getIcd10Code(), row.getDiseaseNameVi(), row.getDiseaseNameEn(),
                        row.getSpecialtyGroup()),
                row.getIcd10Code().toLowerCase(Locale.ROOT),
                orEmpty(VietnameseText.toSearchForm(row.getDiseaseNameVi())),
                orEmpty(VietnameseText.toSearchForm(row.getDiseaseNameEn())));
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }
}
