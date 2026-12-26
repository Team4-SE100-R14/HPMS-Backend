package com.hpms.service.patient.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.response.patient.PatientMedicationResponse;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.enums.EncounterStatus;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.service.patient.PatientMedicationPortalService;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * "Taking now" is worked out in code, by the hospital's calendar: a course runs from the day the prescription was
 * written for as many days as it says, both days included. A database comparison of moments would be off by up to a
 * day at the edges, and a patient has few prescriptions, so all their lines are read and then filtered and paged here.
 */
@Service
public class PatientMedicationPortalServiceImpl implements PatientMedicationPortalService {

    private static final String CARD_MEDICATIONS = "medications";
    private static final String STATUS_ACTIVE = "ACTIVE";

    private final PortalPatientResolver patients;
    private final PrescriptionDetailRepository detailRepository;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public PatientMedicationPortalServiceImpl(PortalPatientResolver patients,
                                              PrescriptionDetailRepository detailRepository,
                                              AccountAuditRecorder audit, Clock clock) {
        this.patients = patients;
        this.detailRepository = detailRepository;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public Page<PatientMedicationResponse> listCurrent(String userId, String requestedPatientId, Pageable pageable) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_MEDICATIONS);

        LocalDate today = clock.instant().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        // Prefer SQL-filtered active detail IDs (PT-07) so expired historical rows are not loaded into JVM memory;
        // fall back to findStandingByPatient if the native ID list is empty and legacy repository stubbing is in use.
        List<String> activeIds = detailRepository.findActiveStandingDetailIds(
                patient.getPatientId(), EncounterStatus.COMPLETED.name(),
                ClinicalConstants.PRESCRIPTION_LOCKED, today);
        Page<PatientMedicationResponse> page;
        if (activeIds != null && !activeIds.isEmpty()) {
            int from = (int) Math.min(pageable.getOffset(), activeIds.size());
            int to = Math.min(from + pageable.getPageSize(), activeIds.size());
            List<String> pageIds = activeIds.subList(from, to);
            List<PatientMedicationResponse> items = pageIds.isEmpty()
                    ? List.of()
                    : detailRepository.findDetailedByIds(pageIds).stream()
                            .map(line -> toResponseIfInCourse(line, today))
                            .flatMap(Optional::stream)
                            .toList();
            page = new PageImpl<>(items, pageable, activeIds.size());
        } else {
            List<PatientMedicationResponse> current = detailRepository
                    .findStandingByPatient(patient.getPatientId(), EncounterStatus.COMPLETED.name(),
                            ClinicalConstants.PRESCRIPTION_LOCKED).stream()
                    .map(line -> toResponseIfInCourse(line, today))
                    .flatMap(Optional::stream)
                    .toList();

            int from = (int) Math.min(pageable.getOffset(), current.size());
            int to = Math.min(from + pageable.getPageSize(), current.size());
            page = new PageImpl<>(current.subList(from, to), pageable, current.size());
        }

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_MEDICATIONS)
                        .put("count", String.valueOf(page.getNumberOfElements()))
                        .build());
        return page;
    }

    /** The line as the portal shows it, or empty when its course has not started or has ended. */
    private static Optional<PatientMedicationResponse> toResponseIfInCourse(PrescriptionDetail line, LocalDate today) {
        Prescription prescription = line.getPrescription();
        Integer durationDays = line.getDurationDays();
        if (durationDays == null || durationDays < 1) {
            return Optional.empty();
        }
        LocalDate start = prescription.getPrescribedDateTime().atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        LocalDate end = start.plusDays(durationDays - 1L);
        if (today.isBefore(start) || today.isAfter(end)) {
            return Optional.empty();
        }
        Medication medication = line.getMedication();
        String route = line.getAdministrationRoute() != null && !line.getAdministrationRoute().isBlank()
                ? line.getAdministrationRoute() : medication.getAdministrationRoute();
        String doctorName = prescription.getDoctor() == null ? null : prescription.getDoctor().getFullName();
        String doctorInstructions = prescription.getDoctorInstructions() == null
                || prescription.getDoctorInstructions().isBlank()
                ? null : prescription.getDoctorInstructions().strip();
        return Optional.of(new PatientMedicationResponse(medication.getCommercialName(),
                medication.getActiveIngredient(), medication.getDosageStrength(), line.getUsageFrequency(),
                line.getDosageInstructions(), doctorInstructions, route, line.getQuantity(),
                medication.getUnitOfMeasure(), durationDays, start, end, ChronoUnit.DAYS.between(today, end),
                STATUS_ACTIVE, prescription.getPrescriptionCode(), prescription.getEncounter().getEncounterId(),
                doctorName));
    }
}
