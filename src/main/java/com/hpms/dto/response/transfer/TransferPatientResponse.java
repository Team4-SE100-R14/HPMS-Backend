package com.hpms.dto.response.transfer;

import java.time.LocalDate;

/** The administrative part of a transfer form. The insurance number is in full, as the other hospital needs it. */
public record TransferPatientResponse(String patientId, String fullName, LocalDate dateOfBirth, String gender,
                                      String address, String healthInsuranceNumber) {
}
