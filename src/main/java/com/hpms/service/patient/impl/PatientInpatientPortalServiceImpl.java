package com.hpms.service.patient.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.patient.DiagnosisResponse;
import com.hpms.dto.response.patient.PatientInpatientSummaryResponse;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.InpatientStatus;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.inpatient.InpatientSummaryRow;
import com.hpms.service.patient.PatientInpatientPortalService;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;

@Service
public class PatientInpatientPortalServiceImpl implements PatientInpatientPortalService {

    private static final String CARD_INPATIENT = "inpatient-records";

    private final PortalPatientResolver patients;
    private final InpatientRecordRepository inpatientRepository;
    private final AccountAuditRecorder audit;

    public PatientInpatientPortalServiceImpl(PortalPatientResolver patients,
                                             InpatientRecordRepository inpatientRepository,
                                             AccountAuditRecorder audit) {
        this.patients = patients;
        this.inpatientRepository = inpatientRepository;
        this.audit = audit;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public Page<PatientInpatientSummaryResponse> listDischargedAdmissions(String userId, String requestedPatientId,
            Pageable pageable) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_INPATIENT);

        Page<PatientInpatientSummaryResponse> page = inpatientRepository
                .findPatientAdmissions(patient.getPatientId(), InpatientStatus.DISCHARGED.name(), pageable)
                .map(PatientInpatientPortalServiceImpl::toSummary);

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_INPATIENT)
                        .put("count", String.valueOf(page.getNumberOfElements()))
                        .build());
        return page;
    }

    private static PatientInpatientSummaryResponse toSummary(InpatientSummaryRow row) {
        DiagnosisResponse diagnosis = row.icd10Code() == null ? null
                : new DiagnosisResponse(row.icd10Code(), row.diseaseName());
        return new PatientInpatientSummaryResponse(row.inpatientId(), row.departmentName(),
                hospitalDayOf(row.admissionDateTime()), hospitalDayOf(row.dischargeDateTime()),
                InpatientStatus.DISCHARGED.name(), row.admissionDiagnosis(), diagnosis, row.dischargeConclusion());
    }

    private static LocalDate hospitalDayOf(Instant moment) {
        return moment == null ? null : moment.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
    }
}
