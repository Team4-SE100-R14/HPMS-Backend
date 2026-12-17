package com.hpms.enums;

/**
 * What a bed card says at a glance. The declaration order is the order of the board: the cards that need attention
 * come first.
 */
public enum BedCardStatus {
    /** A measured value is in the red band. */
    CRITICAL,
    /** A measured value is in the yellow band and none is red. */
    WARNING,
    /** Nothing is out of range, but a value is missing or the patient has no valid sheet yet. */
    INCOMPLETE,
    /** All six values are measured and in range. */
    STABLE,
    /** No patient in the bed. */
    EMPTY,
    /** The bed cannot take a patient (maintenance or waiting for disinfection). */
    MAINTENANCE
}
