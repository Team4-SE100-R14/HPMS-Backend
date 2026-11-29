package com.hpms.mapper;

import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;

import java.util.List;

/** Turns prescriptions and their lines into what a screen reads. */
public final class PrescriptionMapper {

    private PrescriptionMapper() {
    }

    public static PrescriptionResponse toResponse(Prescription prescription, List<PrescriptionDetail> lines) {
        return PrescriptionResponse.from(prescription, lines);
    }

    public static PrescriptionResponse.Line toLine(PrescriptionDetail line) {
        return PrescriptionResponse.Line.from(line);
    }

    public static PrescriptionResponse.Medication toMedication(Medication medication) {
        return PrescriptionResponse.Medication.from(medication);
    }
}
