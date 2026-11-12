package com.hpms.service.account;

import com.hpms.dto.request.account.CreateStaffAccountRequest;
import com.hpms.dto.request.account.UpdateStaffAccountRequest;
import com.hpms.dto.response.account.StaffAccountCreatedResponse;
import com.hpms.dto.response.account.StaffAccountResponse;
import com.hpms.dto.response.account.TemporaryPasswordResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Lifecycle of staff accounts, performed by administrators. Every state-changing method records the acting
 * administrator in the audit trail; {@code actorUserId} is that administrator's account id.
 */
public interface StaffAccountService {

    /** Filters for {@link #list}; a null field means "any". */
    record Query(String role, String status, String departmentCode, String text) {
    }

    /** Creates the staff profile and its login: new staff code, temporary password, MFA not yet enrolled. */
    StaffAccountCreatedResponse create(CreateStaffAccountRequest request, String actorUserId);

    StaffAccountResponse get(String staffId);

    Page<StaffAccountResponse> list(Query query, Pageable pageable);

    /** Changes the given personal details and/or departments; the role is fixed. */
    StaffAccountResponse update(String staffId, UpdateStaffAccountRequest request, String actorUserId);

    /** Disables the login and ends all of its sessions. The account is kept, never deleted. */
    void lock(String staffId, String reason, String actorUserId);

    void unlock(String staffId, String actorUserId);

    /** Replaces the password with a new temporary one and ends all sessions. */
    TemporaryPasswordResponse resetPassword(String staffId, String actorUserId);

    /** Forces the user to enrol MFA again: removes the secret and recovery codes and ends all sessions. */
    void resetMfa(String staffId, String reason, String actorUserId);
}
