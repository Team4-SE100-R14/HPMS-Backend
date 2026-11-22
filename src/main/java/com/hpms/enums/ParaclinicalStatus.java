package com.hpms.enums;

/**
 * Progress of a paraclinical service line and of the order that holds it. The enum name is the value stored in
 * {@code paraclinical_order_detail.detail_status} and {@code paraclinical_order.overall_status}.
 *
 * <pre>PENDING (ChoThucHien) -> PROCESSING (DangThucHien) -> COMPLETED (DaCoKetQua)</pre>
 *
 * <p>An order's status is never set directly; it follows from its service lines ({@link #ofOrder}).
 */
public enum ParaclinicalStatus {
    PENDING,
    PROCESSING,
    COMPLETED;

    /** @return {@code true} when {@code value} is exactly the name of this status */
    public boolean is(String value) {
        return name().equals(value);
    }

    /**
     * Status of an order from the status of all its service lines: all waiting means waiting, all finished means
     * finished (the atomic closure of REQ-PARAC-03), anything else means work has started.
     */
    public static ParaclinicalStatus ofOrder(Iterable<String> detailStatuses) {
        boolean anyLine = false;
        boolean allPending = true;
        boolean allCompleted = true;
        for (String status : detailStatuses) {
            anyLine = true;
            allPending &= PENDING.is(status);
            allCompleted &= COMPLETED.is(status);
        }
        if (!anyLine || allPending) {
            return PENDING;
        }
        return allCompleted ? COMPLETED : PROCESSING;
    }
}
