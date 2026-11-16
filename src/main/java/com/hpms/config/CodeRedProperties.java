package com.hpms.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * How long the front desk has to enter the identity of a Code Red patient, bound from
 * {@code app.encounter.code-red.*}. Nothing happens to the patient when the time is up: the visit holds medical data
 * and stays; the case only shows as overdue in the list of visits without an identity. (How often the application
 * looks for visits to remind about, and whether it does, are read where the reminder is scheduled.)
 *
 * @param identityTtl    time from the start of the visit within which the identity is due
 * @param reminderBefore how long before the due time the front desk is reminded, once per visit
 */
@ConfigurationProperties(prefix = "app.encounter.code-red")
public record CodeRedProperties(
        @DefaultValue("PT12H") Duration identityTtl,
        @DefaultValue("PT1H") Duration reminderBefore
) {

    public CodeRedProperties {
        if (identityTtl.isZero() || identityTtl.isNegative()) {
            throw new IllegalStateException("app.encounter.code-red.identity-ttl must be positive");
        }
        if (reminderBefore.isZero() || reminderBefore.isNegative() || reminderBefore.compareTo(identityTtl) >= 0) {
            throw new IllegalStateException(
                    "app.encounter.code-red.reminder-before must be positive and shorter than identity-ttl");
        }
    }
}
