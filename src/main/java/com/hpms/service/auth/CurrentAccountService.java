package com.hpms.service.auth;

import com.hpms.dto.response.auth.CurrentAccountResponse;

/** What the signed-in user may read about their own account. */
public interface CurrentAccountService {

    /**
     * Reads the caller's own account with the name and departments that are not in the token.
     *
     * @param userId subject of the access token
     * @return the account; the name is the owner's own, so it is not hidden
     */
    CurrentAccountResponse describe(String userId);
}
