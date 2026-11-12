package com.hpms.service.security.notification;

import com.hpms.service.security.notification.impl.LoggingSecurityNotifier;

/**
 * Outbound security alerts to the account owner (email/SMS). The channel is not wired yet;
 * see {@link LoggingSecurityNotifier}.
 */
public interface SecurityNotifier {

    void notifyRecoveryCodeUsed(String userId);

    /** The owner replaced the whole set of recovery codes: every earlier code stopped working. */
    void notifyRecoveryCodesRegenerated(String userId);
}
