package com.hpms.service.monitoring;

/**
 * Published inside the transaction that stores a sheet. The rule engine reacts to it only after the commit, so an
 * evaluation can never see, or fail because of, a sheet that was rolled back (UC-REC-05.1.b includes 05.2.a).
 */
public record VitalSignsRecordedEvent(String vitalsId, String inpatientId) {
}
