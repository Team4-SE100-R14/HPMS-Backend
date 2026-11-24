package com.hpms.service.monitoring;

/** Classifies a stored sheet, applies the rules and stores the alert, if any (UC-REC-05.2.a, 05.2.b, 05.4.*). */
public interface VitalSignsEvaluator {

    /**
     * One transaction for the levels and the alert. Evaluating the same sheet again changes nothing. Pushing the
     * result to the dashboard is left to the caller, so that nothing is announced before it is committed.
     */
    EvaluationOutcome evaluate(String vitalsId);
}
