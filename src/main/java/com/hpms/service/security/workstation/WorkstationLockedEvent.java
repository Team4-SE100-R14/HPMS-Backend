package com.hpms.service.security.workstation;

import java.util.List;

/**
 * Published when a workstation is locked, so that open streams of the session can be closed.
 *
 * @param sessionIds sessions of the locked workstation whose access tokens may still be in use
 */
public record WorkstationLockedEvent(List<String> sessionIds) {
}
