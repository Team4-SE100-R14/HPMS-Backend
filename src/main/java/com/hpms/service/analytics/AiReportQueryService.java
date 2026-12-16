package com.hpms.service.analytics;

import com.hpms.dto.response.analytics.AiReportDetailResponse;
import com.hpms.dto.response.analytics.AiReportDownloadResponse;

/** Read side of UC-REPORT-07: what the administrator console shows after a run. */
public interface AiReportQueryService {

    /** The latest run of a month, {@code YYYY-MM}. */
    AiReportDetailResponse findByMonth(String month);

    AiReportDetailResponse findById(String reportId);

    /** A fresh presigned URL for the verified report; the stored URL is never persisted because it expires. */
    AiReportDownloadResponse download(String reportId);
}
