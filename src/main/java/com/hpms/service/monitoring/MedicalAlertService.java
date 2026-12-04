package com.hpms.service.monitoring;

import com.hpms.dto.response.monitoring.MedicalAlertResponse;

import java.util.Collection;
import java.util.List;

/** The alert desk: what a ward has not yet taken over, and taking an alert over. */
public interface MedicalAlertService {

    /**
     * The alerts of the wards that nobody has taken over, newest first, at most 200. This is how a client catches up
     * when the replay buffer does not cover what it missed (UC-REC-05.3.d).
     */
    List<MedicalAlertResponse> unacknowledged(Collection<String> wards);

    /**
     * Takes an alert over. The first caller wins; a later one gets the alert as the first left it and changes
     * nothing. An alert of a ward the caller does not work in is reported as not found.
     */
    MedicalAlertResponse acknowledge(String alertId, String actorUserId, Collection<String> wards);
}
