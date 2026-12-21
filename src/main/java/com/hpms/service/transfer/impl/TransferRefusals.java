package com.hpms.service.transfer.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.exception.AppException;
import com.hpms.service.encounter.Caller;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;

/** Keeps a trace of refused transfer requests. */
final class TransferRefusals {

    private TransferRefusals() {
    }

    /** Records the refusal in its own transaction; the id from the URL is cut to what the audit column holds. */
    static void record(AccountAuditRecorder audit, Caller caller, String action, String targetId,
                       AppException refusal) {
        String target = targetId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? targetId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : targetId;
        audit.recordRefusal(caller.userId(), action, AuditConstants.ENTITY_HOSPITAL_TRANSFER, target,
                AuditJson.object().put("reason", refusal.getCode()).build());
    }
}
