package com.hpms.dto.response.prescription;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;

import java.time.Instant;
import java.util.List;

/**
 * A prescription as the prescribing screen shows it: its code and status, the doctor, the instructions and every line
 * with the medication it names. {@code status} is {@code DRAFT} (being written), {@code LOCKED} (issued, final) or
 * {@code CANCELLED}.
 *
 * @param prescriptionId        the number of the prescription, {@code DT-YY-xxxx}
 * @param prescribedAt          when the first save created it
 * @param replacesPrescriptionId the locked prescription this one replaces; {@code null} for an ordinary one
 * @param replacementReason     why it replaces it; {@code null} for an ordinary one
 */
public record PrescriptionResponse(
        String prescriptionId,
        String prescriptionCode,
        String status,
        Instant prescribedAt,
        Doctor doctor,
        String doctorInstructions,
        String replacesPrescriptionId,
        String replacementReason,
        List<Line> lines
) {

    public record Doctor(String staffId, String fullName) {
        public static Doctor from(MedicalStaff staff) {
            return staff == null ? null : new Doctor(staff.getStaffId(), staff.getFullName());
        }
    }

    /**
     * One line: how much, how it is taken and for how long. {@code detailId} identifies it when the draft is saved again.
     */
    public record Line(
            String detailId,
            MedicationSummary medication,
            Integer quantity,
            String dosageInstructions,
            String administrationRoute,
            String usageFrequency,
            Integer durationDays
    ) {
        public static Line from(PrescriptionDetail line) {
            return new Line(
                    line.getDetailId(),
                    MedicationSummary.from(line.getMedication()),
                    line.getQuantity(),
                    line.getDosageInstructions(),
                    line.getAdministrationRoute(),
                    line.getUsageFrequency(),
                    line.getDurationDays()
            );
        }
    }

    /**
     * The medication of a line as the formulary describes it; the active ingredient is what the safety checks use.
     * Named apart from the {@link Medication} entity it is built from, so that both can be used here by simple name.
     */
    public record MedicationSummary(
            String medicationId,
            String medicationCode,
            String commercialName,
            String activeIngredient,
            String dosageStrength,
            String unitOfMeasure,
            String dosageForm
    ) {
        public static MedicationSummary from(Medication row) {
            if (row == null) {
                return null;
            }
            return new MedicationSummary(
                    row.getMedicationId(),
                    row.getMedicationCode(),
                    row.getCommercialName(),
                    row.getActiveIngredient(),
                    row.getDosageStrength(),
                    row.getUnitOfMeasure(),
                    row.getDosageForm()
            );
        }
    }

    /** Static factory mapper from Prescription entity and lines to response DTO projection. */
    public static PrescriptionResponse from(Prescription prescription, List<PrescriptionDetail> lines) {
        return new PrescriptionResponse(
                prescription.getPrescriptionId(),
                prescription.getPrescriptionCode(),
                prescription.getStatus(),
                prescription.getPrescribedDateTime(),
                Doctor.from(prescription.getDoctor()),
                prescription.getDoctorInstructions(),
                prescription.getParentPrescription() == null ? null
                        : prescription.getParentPrescription().getPrescriptionId(),
                prescription.getReplacementReason(),
                lines == null ? List.of() : lines.stream().map(Line::from).toList()
        );
    }
}
