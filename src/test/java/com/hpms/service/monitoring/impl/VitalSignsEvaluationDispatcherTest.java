package com.hpms.service.monitoring.impl;

import com.hpms.enums.VitalAssessment;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.service.monitoring.AlertNotification;
import com.hpms.service.monitoring.AlertPublisher;
import com.hpms.service.monitoring.EvaluationOutcome;
import com.hpms.service.monitoring.EvaluationOutcome.Disposition;
import com.hpms.service.monitoring.SuppressedTelemetry;
import com.hpms.service.monitoring.VitalSignsEvaluator;
import com.hpms.service.monitoring.VitalSignsRecordedEvent;
import com.hpms.service.monitoring.rule.ParameterReading;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VitalSignsEvaluationDispatcherTest {

    private static final VitalSignsRecordedEvent EVENT = new VitalSignsRecordedEvent("vit_1", "inp_1");
    private static final ParameterReading RED_SPO2 =
            new ParameterReading(VitalParameter.SPO2, new BigDecimal("88"), VitalLevel.RED);
    private static final AlertNotification ALERT = new AlertNotification("alr_1", "CB-26-0001", VitalLevel.RED,
            "vit_1", "inp_1", "DEP_INPATIENT", "302/Bed-302A", Instant.parse("2026-11-24T03:00:00Z"),
            List.of(RED_SPO2));

    private final VitalSignsEvaluator evaluator = mock(VitalSignsEvaluator.class);
    private final AlertPublisher publisher = mock(AlertPublisher.class);
    private final AccountAuditRecorder audit = mock(AccountAuditRecorder.class);
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    @AfterEach
    void stopPool() {
        pool.shutdownNow();
    }

    private VitalSignsEvaluationDispatcher dispatcher(Duration budget) {
        return new VitalSignsEvaluationDispatcher(evaluator, publisher, audit, pool, budget);
    }

    @Test
    @DisplayName("A fast evaluation should be finished and published before the saving thread is released")
    void fastEvaluationIsPublishedBeforeReturning() {
        when(evaluator.evaluate("vit_1")).thenReturn(new EvaluationOutcome("vit_1", "inp_1", Disposition.EVALUATED,
                VitalAssessment.RED_ALERT, ALERT, List.of(), "DEP_INPATIENT"));

        dispatcher(Duration.ofSeconds(5)).onSheetRecorded(EVENT);

        verify(publisher).publish(ALERT);
        verify(publisher, never()).publishSuppressed(any());
        verify(audit, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Parameters held back by the cooldown should go out as silent telemetry, with no alert")
    void suppressedParametersAreTelemetry() {
        when(evaluator.evaluate("vit_1")).thenReturn(new EvaluationOutcome("vit_1", "inp_1", Disposition.EVALUATED,
                VitalAssessment.RED_ALERT, null, List.of(RED_SPO2), "DEP_INPATIENT"));

        dispatcher(Duration.ofSeconds(5)).onSheetRecorded(EVENT);

        verify(publisher, never()).publish(any());
        verify(publisher).publishSuppressed(new SuppressedTelemetry("vit_1", "inp_1", "DEP_INPATIENT",
                List.of(RED_SPO2)));
    }

    @Test
    @DisplayName("A slow evaluation should not hold the saving thread beyond the budget, and should leave a warning")
    void slowEvaluationCarriesOnAndIsWarnedAbout() {
        when(evaluator.evaluate("vit_1")).thenAnswer(invocation -> {
            Thread.sleep(400);
            return new EvaluationOutcome("vit_1", "inp_1", Disposition.EVALUATED, VitalAssessment.RED_ALERT, ALERT,
                    List.of(), "DEP_INPATIENT");
        });

        long started = System.nanoTime();
        dispatcher(Duration.ofMillis(50)).onSheetRecorded(EVENT);
        long waitedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertThat(waitedMs).isLessThan(300);
        verify(publisher, timeout(3000)).publish(ALERT);
        verify(audit, timeout(3000)).record(isNull(), eq("SYSTEM_WARNING"), eq("vital_signs_evaluation"), eq("vit_1"),
                contains("SLOW_EVALUATION"));
    }

    @Test
    @DisplayName("A failing evaluation should not reach the saving thread and should leave a failure entry")
    void failureIsAuditedNotThrown() {
        when(evaluator.evaluate("vit_1")).thenThrow(new IllegalStateException("no threshold"));

        dispatcher(Duration.ofSeconds(5)).onSheetRecorded(EVENT);

        verify(audit).recordRefusal(isNull(), eq("SYSTEM_WARNING"), eq("vital_signs_evaluation"), eq("vit_1"),
                contains("EVALUATION_FAILED"));
        verify(publisher, never()).publish(any());
    }

    @Test
    @DisplayName("A publisher that fails should not undo or hide the stored alert")
    void publisherFailureIsContained() {
        when(evaluator.evaluate("vit_1")).thenReturn(new EvaluationOutcome("vit_1", "inp_1", Disposition.EVALUATED,
                VitalAssessment.RED_ALERT, ALERT, List.of(), "DEP_INPATIENT"));
        org.mockito.Mockito.doThrow(new IllegalStateException("broker down")).when(publisher).publish(any());

        dispatcher(Duration.ofSeconds(5)).onSheetRecorded(EVENT);

        verify(audit, never()).recordRefusal(any(), any(), any(), any(), any());
    }
}
