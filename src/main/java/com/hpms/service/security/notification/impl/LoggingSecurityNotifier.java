package com.hpms.service.security.notification.impl;

import com.hpms.service.security.notification.SecurityNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Placeholder notifier: records the alert in the application log until an email/SMS gateway exists.
 */
@Component
public class LoggingSecurityNotifier implements SecurityNotifier {

    private static final Logger log = LoggerFactory.getLogger(LoggingSecurityNotifier.class);

    @Override
    public void notifyRecoveryCodeUsed(String userId) {
        log.warn("Security alert: MFA recovery code used for user ID: {}", userId);
    }

    @Override
    public void notifyRecoveryCodesRegenerated(String userId) {
        log.warn("Security alert: MFA recovery codes regenerated for user ID: {}", userId);
    }
}
