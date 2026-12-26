package com.hpms.mapper;

import com.hpms.dto.response.inpatient.AdmissionResponse;
import com.hpms.dto.response.inpatient.AdmissionResponse.DiagnosisSummary;
import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.AdmissionResponse.SourceEncounterSummary;
import com.hpms.dto.response.inpatient.InpatientDepartmentResponse;
import com.hpms.dto.response.inpatient.InpatientQueueItemResponse;
import com.hpms.dto.response.inpatient.ProgressNoteResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.inpatient.InpatientProgressNote;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.repository.inpatient.InpatientQueueRow;

import java.time.Duration;
import java.time.Instant;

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
                admission.getIndicatedAt(),
                new SourceEncounterSummary(sourceEncounter.getEncounterId(), sourceEncounter.getStatus(),
                        sourceEncounter.getCompletionTime(), sourceEncounter.getDisposition(),
                        sourceEncounter.getTreatmentConclusion()));
    }

    /**
     * A waiting patient as the nurse who chooses a bed sees it.
     *
     * @param row the record, with its patient, department and doctor
     * @param now the instant the wait is counted up to
     */
    public static InpatientQueueItemResponse toQueueItem(InpatientQueueRow row, Instant now) {
        return new InpatientQueueItemResponse(
                row.inpatientId(),
                row.patientId(),
                row.patientFullName(),
                row.departmentCode(),
                row.departmentName(),
                row.admissionDiagnosis(),
                row.icd10Code(),
                new DoctorSummary(row.attendingDoctorId(), row.attendingDoctorName()),
                row.indicatedAt(),
                Math.max(0L, Duration.between(row.indicatedAt(), now).toMinutes()));
    }

    /** A progress note as the doctor or nurse reads it in the history of a record. */
    public static ProgressNoteResponse toProgressNoteResponse(InpatientProgressNote note) {
        return new ProgressNoteResponse(
                note.getNoteId(),
                note.getInpatientRecord().getInpatientId(),
                note.getNoteDateTime(),
                toDoctorSummary(note.getDoctor()),
                note.getClinicalNarrative(),
                note.getAssessment(),
                note.getExaminationFindings(),
                note.getCareInstructions());
    }

    /** A department a patient can be admitted to, as a choice on the admission form. */
    public static InpatientDepartmentResponse toDepartmentResponse(Department department) {
        return new InpatientDepartmentResponse(department.getDepartmentCode(), department.getDepartmentName());
    }

    /** A doctor as a choice for the doctor in charge, or as the doctor of a record. */
    public static DoctorSummary toDoctorSummary(MedicalStaff doctor) {
        return new DoctorSummary(doctor.getStaffId(), doctor.getFullName());
    }

    private static DiagnosisSummary toDiagnosisSummary(Icd10Diagnosis diagnosis) {
        return diagnosis == null ? null : new DiagnosisSummary(diagnosis.getIcd10Code(), diagnosis.getDiseaseNameVi());
    }
}
