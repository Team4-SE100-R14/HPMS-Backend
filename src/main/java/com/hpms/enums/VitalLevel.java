package com.hpms.enums;

/**
 * Where a measured value falls against its thresholds (REQ-REC-02). {@code MISSING} is a parameter that was not
 * measured: it is never read as {@code NORMAL}. Only {@code RED} and {@code YELLOW} are stored as the severity of an
 * alert.
 */
public enum VitalLevel {
    NORMAL,
    YELLOW,
    RED,
    MISSING
}
