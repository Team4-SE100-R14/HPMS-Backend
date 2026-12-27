package com.hpms.service.account;

import com.hpms.dto.response.account.PatientAccountAdminResponse;
import com.hpms.dto.response.account.PatientTemporaryPasswordResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Administrators looking after patients' logins: seeing their state, locking them, and recovering access when
 * a patient forgets the password or loses the authenticator (there is no self-service recovery).
 */
public interface PatientAccountAdminService {

    record Query(String status, String text) {
    }

    Page<PatientAccountAdminResponse> list(Query query, Pageable pageable);

    PatientAccountAdminResponse get(String patientCode);

    void lock(String patientCode, String reason, String actorUserId);

    void unlock(String patientCode, String actorUserId);

    PatientTemporaryPasswordResponse resetPassword(String patientCode, String actorUserId);

    void resetMfa(String patientCode, String reason, String actorUserId);

    PatientAccountAdminResponse lockHealthRecord(String patientCode, String reason, String actorUserId);
}
