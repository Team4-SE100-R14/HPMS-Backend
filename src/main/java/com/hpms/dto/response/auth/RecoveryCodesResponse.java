package com.hpms.dto.response.auth;

import java.util.List;

/**
 * The new set of recovery codes, shown once. They are stored only as hashes, so they cannot be retrieved again.
 */
public record RecoveryCodesResponse(List<String> recoveryCodes) {

    /** Keeps the codes out of accidental logging. */
    @Override
    public String toString() {
        return "RecoveryCodesResponse[count=" + recoveryCodes.size() + "]";
    }
}
