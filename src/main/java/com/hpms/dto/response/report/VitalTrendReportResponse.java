package com.hpms.dto.response.report;

import com.hpms.enums.VitalParameter;
import com.hpms.enums.VitalResolution;

import java.time.Instant;
import java.util.List;

/**
 * UC-REPORT-03: the history of the chosen vital signs of one patient. {@code points} are the real measurements,
 * oldest first (only the latest {@code MAX_SERIES_POINTS} when {@code pointsTruncated}); {@code buckets} summarise all
 * of them by period. {@code trendAvailable} is false below two measurements: then only the points are to be drawn.
 */
public record VitalTrendReportResponse(
        String patientId,
        VitalResolution resolution,
        Instant generatedAt,
        List<Series> series
) {

    public record Series(
            VitalParameter parameter,
            ReferenceRange referenceRange,
            boolean trendAvailable,
            String message,
            boolean pointsTruncated,
            List<Point> points,
            List<Bucket> buckets
    ) {
    }

    /** The configured thresholds; the normal range lies between {@code yellowLowMax} and {@code yellowHighMin}. */
    public record ReferenceRange(Double redLowMax, Double yellowLowMax, Double yellowHighMin, Double redHighMin) {
    }

    /** {@code alerted}: this measurement once raised a medical alert. */
    public record Point(Instant time, double value, boolean alerted) {
    }

    public record Bucket(String period, long count, double average, double min, double max, long alertedCount) {
    }
}
