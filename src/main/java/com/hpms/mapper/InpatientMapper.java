package com.hpms.mapper;

import com.hpms.dto.response.inpatient.AdmissionResponse;
import com.hpms.dto.response.inpatient.AdmissionResponse.DiagnosisSummary;
import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.AdmissionResponse.SourceEncounterSummary;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.inpatient.InpatientRecord;

/** Turns inpatient records into what a screen reads. */
public final class InpatientMapper {

    private InpatientMapper() {
    }

    /**
     * An admission as the doctor who ordered it sees it.
     *
     * @param admission       the inpatient record
     * @param sourceEncounter the visit it was admitted from
     */
    public static AdmissionResponse toAdmissionResponse(InpatientRecord admission, ClinicalEncounter sourceEncounter) {
        return new AdmissionResponse(
                admission.getInpatientId(),
                admission.getStatus(),
                sourceEncounter.getPatient().getPatientId(),
                admission.getAdmittingDepartment().getDepartmentCode(),
                toDoctorSummary(admission.getAttendingDoctor()),
                admission.getAdmissionDiagnosis(),
                toDiagnosisSummary(admission.getIcd10Diagnosis()),
                admission.getAdmissionDateTime(),
                new SourceEncounterSummary(sourceEncounter.getEncounterId(), sourceEncounter.getStatus(),
                        sourceEncounter.getCompletionTime()));
    }

    private static DoctorSummary toDoctorSummary(MedicalStaff doctor) {
        return new DoctorSummary(doctor.getStaffId(), doctor.getFullName());
    }

    private static DiagnosisSummary toDiagnosisSummary(Icd10Diagnosis diagnosis) {
        return diagnosis == null ? null : new DiagnosisSummary(diagnosis.getIcd10Code(), diagnosis.getDiseaseNameVi());
    }
}
