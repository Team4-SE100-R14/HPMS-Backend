package com.hpms.service.monitoring;

import com.hpms.dto.response.inpatient.BedCardResponse;

/**
 * A bed whose card changed because a patient was given the bed or left it, offered to the ward dashboard as a silent
 * update: it replaces the card of the bed and opens no banner.
 */
public record BedUpdatedNotification(String departmentCode, BedCardResponse card) {
}
