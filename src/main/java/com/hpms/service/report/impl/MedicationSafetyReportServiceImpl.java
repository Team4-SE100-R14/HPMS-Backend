package com.hpms.service.report.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.PrescriptionConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.report.MedicationSafetyReportResponse;
import com.hpms.dto.response.report.MedicationSafetyReportResponse.DoctorCompliance;
import com.hpms.dto.response.report.MedicationSafetyReportResponse.InteractionPair;
import com.hpms.dto.response.report.MedicationSafetyReportResponse.MissingCheck;
import com.hpms.dto.response.report.MedicationSafetyReportResponse.OverrideCase;
import com.hpms.dto.response.report.MedicationSafetyReportResponse.WarningCounts;
import com.hpms.entity.prescription.StoredSafetyWarning;
import com.hpms.enums.DdiSeverity;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.repository.report.MedicationSafetyReportRepository;
import com.hpms.repository.report.MedicationSafetyReportRepository.CaseRow;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.report.MedicationSafetyReportService;
import com.hpms.service.report.ReportPeriod;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class MedicationSafetyReportServiceImpl implements MedicationSafetyReportService {

    private static final String ALLERGY_ANAPHYLAXIS = "ANAPHYLAXIS";

    private final MedicationSafetyReportRepository repository;
    private final EncounterAccessPolicy accessPolicy;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public MedicationSafetyReportServiceImpl(MedicationSafetyReportRepository repository,
                                             EncounterAccessPolicy accessPolicy, ObjectMapper objectMapper,
                                             Clock clock) {
        this.repository = repository;
        this.accessPolicy = accessPolicy;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MedicationSafetyReportResponse generate(Caller caller, LocalDate from, LocalDate to,
                                                   List<DdiSeverity> severities, String doctorId, String medication) {
        Instant now = clock.instant();
        ReportPeriod period = ReportPeriod.of(from, to, now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate());
        String scopedDoctor = Role.DOCTOR.is(caller.role())
                ? accessPolicy.staffIdOf(caller.userId())
                        .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING))
                : blankToNull(doctorId);
        String name = blankToNull(medication);
        Set<DdiSeverity> wanted = severities == null || severities.isEmpty()
                ? EnumSet.allOf(DdiSeverity.class) : EnumSet.copyOf(severities);

        List<CaseRow> rows = repository.cases(period.start(), period.end(), scopedDoctor,
                name == null ? null : "%" + name.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%",
                name);

        long checked = 0;
        long unreadable = 0;
        long[] warnings = new long[3];
        long unverified = 0;
        long overrides = 0;
        long overridesNoReason = 0;
        long unresolved = 0;
        List<OverrideCase> overrideList = new ArrayList<>();
        List<MissingCheck> missing = new ArrayList<>();
        Map<String, long[]> pairs = new LinkedHashMap<>(); // key -> count, worst severity ordinal
        Map<String, String[]> pairNames = new LinkedHashMap<>();
        Map<String, Doctor> doctors = new LinkedHashMap<>();

        for (CaseRow row : rows) {
            Doctor doctor = doctors.computeIfAbsent(row.getDoctorId(), id -> new Doctor(id, row.getDoctorName()));
            doctor.locked++;
            if (row.getCheckId() == null) {
                doctor.missing++;
                missing.add(new MissingCheck(row.getPrescriptionCode(), row.getDoctorId(), row.getDoctorName(),
                        row.getPrescribedAt()));
                continue;
            }
            checked++;
            doctor.checked++;
            List<StoredSafetyWarning> cards = parse(row.getWarnings());
            if (cards == null) {
                unreadable++;
                cards = List.of();
            }
            DdiSeverity worst = null;
            boolean inScope = false;
            for (StoredSafetyWarning card : cards) {
                if (PrescriptionConstants.WARNING_TYPE_INTERACTION_UNVERIFIED.equals(card.warningType())) {
                    unverified++;
                    continue;
                }
                DdiSeverity severity = severityOf(card.severity());
                if (severity == null) {
                    continue;
                }
                if (severity == DdiSeverity.SEVERE) {
                    worst = DdiSeverity.SEVERE;
                } else if (worst == null || severity.ordinal() < worst.ordinal()) {
                    worst = severity;
                }
                if (!wanted.contains(severity)) {
                    continue;
                }
                inScope = true;
                warnings[severity.ordinal()]++;
                if (PrescriptionConstants.WARNING_TYPE_INTERACTION.equals(card.warningType())
                        && card.ingredientA() != null && card.ingredientB() != null) {
                    String a = card.ingredientA().strip().toLowerCase(Locale.ROOT);
                    String b = card.ingredientB().strip().toLowerCase(Locale.ROOT);
                    String key = a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
                    long[] stat = pairs.computeIfAbsent(key, k -> new long[] {0, severity.ordinal()});
                    stat[0]++;
                    stat[1] = Math.min(stat[1], severity.ordinal());
                    pairNames.putIfAbsent(key, a.compareTo(b) <= 0
                            ? new String[] {card.ingredientA().strip(), card.ingredientB().strip()}
                            : new String[] {card.ingredientB().strip(), card.ingredientA().strip()});
                }
            }
            // the database never locks over a BLOCK or a severe card; a row that does is data to be reviewed
            if (PrescriptionConstants.DECISION_BLOCK.equals(row.getDecision()) || worst == DdiSeverity.SEVERE) {
                unresolved++;
            }
            if (PrescriptionConstants.DECISION_WARNING.equals(row.getDecision())
                    && (inScope || severities == null || severities.isEmpty())) {
                boolean hasReason = row.getJustification() != null && !row.getJustification().isBlank();
                overrides++;
                doctor.overrides++;
                if (!hasReason) {
                    overridesNoReason++;
                    doctor.overridesNoReason++;
                }
                if (overrideList.size() < ReportConstants.MAX_CASE_LIST) {
                    overrideList.add(new OverrideCase(row.getPrescriptionCode(), row.getDoctorId(), row.getDoctorName(),
                            worst, row.getJustification(), row.getPrescribedAt()));
                }
            }
        }
        List<InteractionPair> topPairs = pairs.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, long[]>>comparingLong(e -> -e.getValue()[0])
                        .thenComparing(Map.Entry::getKey))
                .limit(ReportConstants.TOP_PAIRS)
                .map(e -> new InteractionPair(pairNames.get(e.getKey())[0], pairNames.get(e.getKey())[1],
                        DdiSeverity.values()[(int) e.getValue()[1]], e.getValue()[0]))
                .toList();
        return new MedicationSafetyReportResponse(from, to,
                severities == null ? List.of() : List.copyOf(severities),
                scopedDoctor, name, now, rows.isEmpty(), rows.size(), checked, missing.size(), unreadable,
                new WarningCounts(warnings[DdiSeverity.SEVERE.ordinal()], warnings[DdiSeverity.MODERATE.ordinal()],
                        warnings[DdiSeverity.MILD.ordinal()]),
                unverified, overrides, overridesNoReason, unresolved, overrideList, topPairs,
                doctors.values().stream().map(Doctor::toResponse).toList(),
                missing.size() > ReportConstants.MAX_CASE_LIST ? missing.subList(0, ReportConstants.MAX_CASE_LIST)
                        : missing);
    }

    /** Null for a severity this report does not know (an informational card). */
    private static DdiSeverity severityOf(String severity) {
        if (severity == null) {
            return null;
        }
        if (ALLERGY_ANAPHYLAXIS.equalsIgnoreCase(severity)) {
            return DdiSeverity.SEVERE;
        }
        for (DdiSeverity candidate : DdiSeverity.values()) {
            if (candidate.name().equalsIgnoreCase(severity)) {
                return candidate;
            }
        }
        return null;
    }

    /** Null when the stored JSON cannot be read. */
    private List<StoredSafetyWarning> parse(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<StoredSafetyWarning>>() {
            });
        } catch (JacksonException unreadable) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static final class Doctor {
        private final String id;
        private final String name;
        private long locked;
        private long checked;
        private long missing;
        private long overrides;
        private long overridesNoReason;

        Doctor(String id, String name) {
            this.id = id;
            this.name = name;
        }

        DoctorCompliance toResponse() {
            double rate = locked == 0 ? 0 : Math.round(checked * 10000.0 / locked) / 100.0;
            return new DoctorCompliance(id, name, locked, checked, missing, overrides, overridesNoReason, rate);
        }
    }
}
