package com.hpms.service.account;

import com.hpms.dto.request.account.RegisterPatientAccountRequest;
import com.hpms.dto.response.account.PatientAccountResponse;

/**
 * Patients opening their own login on a record the reception already created.
 */
public interface PatientAccountService {

    /**
     * Creates the account when the code, citizen id and date of birth match a record that has no account yet.
     * Every kind of mismatch gives the same answer, and attempts are limited per patient code and per client
     * address.
     *
     * @param clientAddress where the request came from, used only for the attempt limit
     */
    PatientAccountResponse register(RegisterPatientAccountRequest request, String clientAddress);
}
