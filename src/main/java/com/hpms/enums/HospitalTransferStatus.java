package com.hpms.enums;

/**
 * Lifecycle of a transfer form. The enum name is the value stored in {@code hospital_transfer.status}.
 *
 * <pre>ISSUED -> DEPARTED or CANCELLED; both ends are final</pre>
 */
public enum HospitalTransferStatus {
    /** Signed and in effect: the patient is still here and still being treated. */
    ISSUED,
    /** The patient has left for the other hospital. */
    DEPARTED,
    /** Withdrawn before the patient left. */
    CANCELLED;

    /** @return {@code true} when {@code value} is exactly the name of this status */
    public boolean is(String value) {
        return name().equals(value);
    }
}
