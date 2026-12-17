package com.hpms.service.analytics;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Produces the de-identified operational metrics in the flat, snake_case shape that the AWS
 * {@code incremental_extract} Lambda expects before it writes them to the Bronze bucket.
 *
 * <p>The lakehouse schema is hospital-wide (the backend aggregates per month, not per department), so every record
 * carries {@code department_code = "ALL"}. Metrics the backend does not track (medication stock-outs, revenue) are
 * emitted as {@code 0} so the deterministic Data Quality gate still accepts the row.
 */
public interface IncrementalMetricsService {

    /**
     * @param since watermark of the previous extraction; {@code null} or the epoch returns every completed month
     * @return one flat record per completed month that ends after {@code since}, oldest first
     */
    List<Map<String, Object>> extract(Instant since);
}
