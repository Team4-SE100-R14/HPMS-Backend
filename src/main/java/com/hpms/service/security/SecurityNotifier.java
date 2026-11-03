package com.hpms.service.security;

/**
 * Outbound security alerts to the account owner (email/SMS). The channel is not wired yet;
 * see {@link LoggingSecurityNotifier}.
 */
public interface SecurityNotifier {

    void notifyRecoveryCodeUsed(String userId);
}
