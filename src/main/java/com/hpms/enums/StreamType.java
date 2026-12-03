package com.hpms.enums;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * The SSE streams that can be opened with a ticket instead of a Bearer header. A ticket is good for one stream only.
 * The roles repeat the {@code @PreAuthorize} of the stream's controller, so that no ticket is issued for a stream the
 * caller could not open.
 */
public enum StreamType {

    /** Vital-sign alerts of the caller's wards ({@code AlertController}). */
    ALERTS("/api/v1/monitoring/alerts/stream", EnumSet.of(Role.NURSE, Role.DOCTOR)),

    /** Reception queues of the caller's departments ({@code EncounterController}). */
    ENCOUNTER_QUEUE("/api/v1/encounters/queue/stream", EnumSet.of(Role.RECEPTIONIST, Role.NURSE, Role.DOCTOR)),

    /** "Order completed" events of the signed-in doctor ({@code ParaclinicalOrderController}). */
    PARACLINICAL_EVENTS("/api/v1/paraclinical/events", EnumSet.of(Role.DOCTOR));

    private final String path;
    private final Set<Role> allowedRoles;

    StreamType(String path, Set<Role> allowedRoles) {
        this.path = path;
        this.allowedRoles = allowedRoles;
    }

    /** @return {@code true} when a user with this role may open the stream */
    public boolean allows(String role) {
        return allowedRoles.stream().anyMatch(allowed -> allowed.is(role));
    }

    /** @return the stream served at this request path, if any */
    public static Optional<StreamType> ofPath(String requestPath) {
        for (StreamType type : values()) {
            if (type.path.equals(requestPath)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
