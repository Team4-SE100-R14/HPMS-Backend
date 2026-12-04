package com.hpms.service.monitoring.impl;

import com.hpms.config.MonitoringConfig;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.EvaluationOutcome;
import com.hpms.service.monitoring.VitalsTelemetry;
import com.hpms.service.monitoring.VitalSignsEvaluator;
import com.hpms.service.monitoring.VitalSignsRecordedEvent;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Starts the evaluation of a sheet once its transaction has committed. The evaluation runs on the worker pool and the
 * saving thread waits for it for at most the budget (200 ms, REQ-REC-03): normally the alert exists before the
 * response is sent, and a slower evaluation carries on in the pool while the response goes out. An evaluation that
 * exceeds the budget leaves a warning in the audit log; one that fails leaves a failure entry. Neither can undo
 * the sheet, which is already stored.
 */
@Component
public class VitalSignsEvaluationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(VitalSignsEvaluationDispatcher.class);

    private final VitalSignsEvaluator evaluator;
    private final AlertPublisher publisher;
    private final AccountAuditRecorder audit;
    private final ExecutorService executor;
    private final Duration budget;

    public VitalSignsEvaluationDispatcher(VitalSignsEvaluator evaluator, AlertPublisher publisher,
                                          AccountAuditRecorder audit,
                                          @Qualifier(MonitoringConfig.EVALUATION_EXECUTOR) ExecutorService executor,
                                          @Value(MonitoringConstants.EVALUATION_BUDGET_PROPERTY) Duration budget) {
        this.evaluator = evaluator;
        this.publisher = publisher;
        this.audit = audit;
        this.executor = executor;
        this.budget = budget;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSheetRecorded(VitalSignsRecordedEvent event) {
        // 1. The sheet is already committed. Start its evaluation on a worker thread.
        Future<?> running = executor.submit(() -> run(event.vitalsId()));
        try {
            // 2. Wait for it, but only up to the budget (200 ms by default), so saving a sheet never hangs on the engine.
            running.get(budget.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // 3. Too slow: stop waiting and let the response go out. The evaluation carries on in the pool, and run()
            //    writes a SYSTEM_WARNING audit entry when it finishes.
            log.debug("Evaluation of sheet {} outlasts the budget and carries on in the pool", event.vitalsId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            // run() answers for its own failures
            log.debug("Evaluation task of sheet {} ended abnormally", event.vitalsId(), e);
        }
    }

    private void run(String vitalsId) {
        long started = System.nanoTime();
        EvaluationOutcome outcome;
        try {
            outcome = evaluator.evaluate(vitalsId);
        } catch (RuntimeException e) {
            log.error("Evaluation of sheet {} failed", vitalsId, e);
            warn(vitalsId, "EVALUATION_FAILED", e.getClass().getSimpleName(), 0, false);
            return;
        }
        publish(outcome);
        long elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
        if (elapsedMs > budget.toMillis()) {
            warn(vitalsId, "SLOW_EVALUATION", null, elapsedMs, true);
        }
    }

    private void publish(EvaluationOutcome outcome) {
        // each on its own: a failing alert broadcast must not hold back the silent update, nor the other way round
        if (outcome.alert() != null) {
            try {
                publisher.publish(outcome.alert());
            } catch (RuntimeException e) {
                // the alert is stored; staff still find it among the unacknowledged ones
                log.error("Could not publish the alert of sheet {}", outcome.vitalsId(), e);
            }
        }
        if (outcome.disposition() == EvaluationOutcome.Disposition.EVALUATED) {
            try {
                // the newest sheet of the patient: the dashboard refreshes the numbers without a banner
                publisher.publishTelemetry(new VitalsTelemetry(outcome.vitalsId(), outcome.inpatientId(),
                        outcome.location(), outcome.measuredAt(), outcome.readings(), outcome.suppressed()));
            } catch (RuntimeException e) {
                log.error("Could not publish the values of sheet {}", outcome.vitalsId(), e);
            }
        }
    }

    private void warn(String vitalsId, String reason, String error, long durationMs, boolean succeeded) {
        try {
            AuditJson diff = AuditJson.object().put("reason", reason)
                    .put("budgetMs", String.valueOf(budget.toMillis()));
            if (durationMs > 0) {
                diff.put("durationMs", String.valueOf(durationMs));
            }
            if (error != null) {
                diff.put("error", error);
            }
            if (succeeded) {
                audit.record(null, AuditConstants.ACTION_SYSTEM_WARNING, AuditConstants.ENTITY_VITAL_EVALUATION,
                        vitalsId, diff.build());
            } else {
                audit.recordRefusal(null, AuditConstants.ACTION_SYSTEM_WARNING, AuditConstants.ENTITY_VITAL_EVALUATION,
                        vitalsId, diff.build());
            }
        } catch (RuntimeException e) {
            log.error("Could not write the evaluation warning of sheet {}", vitalsId, e);
        }
    }
}
