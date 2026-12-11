package com.hpms.dto.response.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.BedCardResponse.VitalReading;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;

import java.time.Instant;
import java.util.List;

/**
 * One bed with everything its card shows plus what the card leaves out: where it is and, for an occupied bed, the
 * doctor in charge and how long the patient has been in hospital.
 */
public record BedDetailResponse(
        String bedId,
        String bedLabel,
        BedStatus bedStatus,
        BedCardStatus cardStatus,
        String roomNumber,
        String departmentCode,
        String departmentName,
        String inpatientId,
        String patientCode,
        String patientName,
        DoctorSummary attendingDoctor,
        String admissionDiagnosis,
        Instant admittedAt,
        Long daysInHospital,
        Instant bedOccupiedSince,
        Instant measuredAt,
        List<VitalReading> readings) {
}
