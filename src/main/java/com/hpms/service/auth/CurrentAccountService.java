package com.hpms.service.auth;

import com.hpms.dto.request.auth.UpdateOwnStaffProfileRequest;
import com.hpms.dto.request.patient.AvatarUploadInitRequest;
import com.hpms.dto.response.auth.CurrentAccountResponse;
import com.hpms.dto.response.auth.OwnAccountProfileResponse;
import com.hpms.dto.response.patient.AvatarUploadInitResponse;

/** What the signed-in user may read and update about their own account. */
public interface CurrentAccountService {

    /**
     * Reads the caller's own account with the name, departments, and avatar URL that are not in the token.
     *
     * @param userId subject of the access token
     * @return the account; the name is the owner's own, so it is not hidden
     */
    CurrentAccountResponse describe(String userId);

    /** Reads the signed-in user's self-service profile details. */
    OwnAccountProfileResponse profile(String userId);

    /** Self-service update of a staff member's basic contact details (phone number and address). */
    OwnAccountProfileResponse updateProfile(String userId, UpdateOwnStaffProfileRequest request);

    /** Issues a short-lived signed S3 PUT URL for uploading a profile avatar image (<= 5 MB). */
    AvatarUploadInitResponse initAvatarUpload(String userId, AvatarUploadInitRequest request);

    /** Confirms an uploaded avatar object in S3 and attaches it to the signed-in account. */
    OwnAccountProfileResponse confirmAvatarUpload(String userId, String objectKey);
}
