package com.hpms.enums;

/**
 * The verdict of the rule engine on one sheet (REQ-REC-03). No score such as NEWS2 or MEWS is computed: the verdict
 * only follows the single-parameter rules.
 */
public enum VitalAssessment {
    /** R1: at least one parameter is Red. */
    RED_ALERT,
    /** R2: no Red and at least the configured number of Yellow parameters. */
    YELLOW_ALERT,
    /** R3: nothing breached and every parameter was measured. */
    STABLE,
    /** Nothing breached, but some parameter was not measured, so the sheet cannot be called stable. */
    INCOMPLETE_VITAL_SIGNS
}
