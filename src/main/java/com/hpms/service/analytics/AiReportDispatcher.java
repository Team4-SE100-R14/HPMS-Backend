package com.hpms.service.analytics;

/** Starts the n8n workflow of the monthly AI report. */
public interface AiReportDispatcher {

    /**
     * @return {@code true} when the workflow accepted the run; {@code false} when the gateway is not configured or
     * unreachable, in which case the SRS fallback (standard statistical report) applies
     */
    boolean dispatch(AiReportDispatch dispatch);
}
