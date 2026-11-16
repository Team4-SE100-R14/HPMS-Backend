package com.hpms.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * How long the front desk has to enter the identity of a Code Red patient, bound from
 * {@code app.encounter.code-red.*}. Nothing happens to the patient when the time is up: the visit holds medical data
 * and stays; the case only shows as overdue in the list of visits without an identity. (Whether the reminder runs
 * at all is read where it is scheduled.)
 *
 * <p>The reminder does not have to come at an exact moment, but it must leave time to act. A visit is reminded about
 * on the first scan after it comes within {@code reminderBefore} of its due time, so the reminder arrives between
 * {@code reminderBefore - checkInterval} and {@code reminderBefore} before the due time. {@code reminderBefore} must
 * therefore be at least {@code checkInterval}, or a visit could be reminded about only after it was due.
 *
 * @param identityTtl    time from the start of the visit within which the identity is due
 * @param reminderBefore how long before the due time the front desk is reminded, once per visit
 * @param checkInterval  how often the application looks for visits to remind about
 */
@ConfigurationProperties(prefix = "app.encounter.code-red")
public record CodeRedProperties(
        @DefaultValue("PT12H") Duration identityTtl,
        @DefaultValue("PT1H") Duration reminderBefore,
        @DefaultValue("PT30M") Duration checkInterval
) {

    public CodeRedProperties {
        if (identityTtl.isZero() || identityTtl.isNegative()) {
            throw new IllegalStateException("app.encounter.code-red.identity-ttl must be positive");
        }
        if (reminderBefore.isZero() || reminderBefore.isNegative() || reminderBefore.compareTo(identityTtl) >= 0) {
            throw new IllegalStateException(
                    "app.encounter.code-red.reminder-before must be positive and shorter than identity-ttl");
        }
        if (checkInterval.isZero() || checkInterval.isNegative()) {
            throw new IllegalStateException("app.encounter.code-red.check-interval must be positive");
        }
        if (checkInterval.compareTo(reminderBefore) > 0) {
            throw new IllegalStateException(
                    "app.encounter.code-red.check-interval must not be longer than reminder-before, or a visit "
                            + "could be reminded about only after its identity was due");
        }
    }
}
