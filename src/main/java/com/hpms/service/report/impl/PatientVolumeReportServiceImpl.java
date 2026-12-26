package com.hpms.service.report.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.report.PatientVolumeReportResponse;
import com.hpms.dto.response.report.PatientVolumeReportResponse.LabelCount;
import com.hpms.dto.response.report.PatientVolumeReportResponse.PeriodCount;
import com.hpms.enums.AgeGroup;
import com.hpms.enums.EncounterDisposition;
import com.hpms.enums.ReportAggregation;
import com.hpms.repository.report.PatientVolumeReportRepository;
import com.hpms.repository.report.PatientVolumeReportRepository.OutcomeRow;
import com.hpms.repository.report.PatientVolumeReportRepository.ProfileRow;
import com.hpms.repository.report.PatientVolumeReportRepository.Totals;
import com.hpms.service.report.PatientVolumeReportService;
import com.hpms.service.report.ReportPeriod;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Service
public class PatientVolumeReportServiceImpl implements PatientVolumeReportService {

    private static final String ZONE = AccountConstants.HOSPITAL_ZONE.getId();
    private static final List<String> GENDERS = List.of("MALE", "FEMALE", "OTHER");

    private final PatientVolumeReportRepository repository;
    private final Clock clock;

    public PatientVolumeReportServiceImpl(PatientVolumeReportRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PatientVolumeReportResponse generate(LocalDate from, LocalDate to, ReportAggregation mode) {
        Instant now = clock.instant();
        ReportPeriod period = ReportPeriod.of(from, to, now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate());
        Totals totals = repository.totals(period.start(), period.end());
        if (totals.getPatients() == 0) {
            return new PatientVolumeReportResponse(from, to, mode, now, true, 0, 0, 0, List.of(), List.of(), List.of(),
                    List.of());
        }
        List<ProfileRow> profile = repository.profile(period.start(), period.end(), ZONE);
        Map<AgeGroup, Long> ages = new EnumMap<>(AgeGroup.class);
        Map<String, Long> genders = new java.util.HashMap<>();
        for (ProfileRow row : profile) {
            if (row.getAge() != null && row.getAge() >= 0) {
                ages.merge(AgeGroup.of(row.getAge()), row.getPatients(), Long::sum);
            }
            genders.merge(row.getGender(), row.getPatients(), Long::sum);
        }
        Map<String, Long> outcomes = new java.util.HashMap<>();
        for (OutcomeRow row : repository.outcomes(period.start(), period.end())) {
            outcomes.put(row.getOutcome(), row.getTotal());
        }
        List<PeriodCount> periods = repository.periods(period.start(), period.end(), ZONE, mode.sqlPattern())
                .stream().map(r -> new PeriodCount(r.getPeriod(), r.getPatients(), r.getIntakes())).toList();
        return new PatientVolumeReportResponse(from, to, mode, now, false, totals.getPatients(), totals.getVisits(),
                totals.getAdmissions(),
                Stream.of(AgeGroup.values()).map(g -> new LabelCount(g.name(), ages.getOrDefault(g, 0L))).toList(),
                GENDERS.stream().map(g -> new LabelCount(g, genders.getOrDefault(g, 0L))).toList(),
                Stream.concat(Stream.of(EncounterDisposition.values()).map(Enum::name),
                                Stream.of(ReportConstants.OUTCOME_UNCLASSIFIED))
                        .map(o -> new LabelCount(o, outcomes.getOrDefault(o, 0L))).toList(),
                periods);
    }
}
