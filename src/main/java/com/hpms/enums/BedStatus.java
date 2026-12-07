package com.hpms.enums;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Status of a bed in {@code bed.bed_status}: free, in use or under maintenance.
 * Transitions follow {@code AVAILABLE -> OCCUPIED -> MAINTENANCE -> AVAILABLE}.
 */
public enum BedStatus {
    AVAILABLE,
    OCCUPIED,
    MAINTENANCE;

    private static final Map<BedStatus, Set<BedStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(BedStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(AVAILABLE, EnumSet.of(OCCUPIED));
        ALLOWED_TRANSITIONS.put(OCCUPIED, EnumSet.of(MAINTENANCE));
        ALLOWED_TRANSITIONS.put(MAINTENANCE, EnumSet.of(AVAILABLE));
    }

    /** @return {@code true} when a bed in this status may move directly to {@code target}. */
    public boolean canTransitionTo(BedStatus target) {
        return target != null && ALLOWED_TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }
}
