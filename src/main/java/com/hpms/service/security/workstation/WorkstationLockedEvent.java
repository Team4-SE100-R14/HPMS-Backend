package com.hpms.service.security.workstation;

/**
 * Published when a workstation is locked, so that open streams of the session can be closed.
 *
 * @param sessionId session whose workstation was locked
 */
public record WorkstationLockedEvent(String sessionId) {
}
