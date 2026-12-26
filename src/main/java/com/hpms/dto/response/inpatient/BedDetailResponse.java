package com.hpms.dto.response.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;
import com.hpms.dto.response.inpatient.BedCardResponse.VitalReading;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;

import java.time.Instant;
import java.util.List;

/**
 * One bed with everything its card shows plus what the card leaves out: where it is and, for an occupied bed, the
 * doctor in charge, how long the patient has been in hospital, display-masked identity fields (REQ-ADM-05), and
 * plaintext health insurance number when present.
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
        List<VitalReading> readings,
        String citizenIdMasked,
        String phoneNumberMasked,
        String healthInsuranceNumber,
        String emergencyContactName,
        String emergencyContactPhoneMasked) {

    public BedDetailResponse(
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
        this(bedId, bedLabel, bedStatus, cardStatus, roomNumber, departmentCode, departmentName, inpatientId,
                patientCode, patientName, attendingDoctor, admissionDiagnosis, admittedAt, daysInHospital,
                bedOccupiedSince, measuredAt, readings, null, null, null, null, null);
    }
}
