package com.hpms.repository.report;

import com.hpms.entity.analytics.SystemAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

/**
 * Read-only search of {@code system_audit_log} for UC-REPORT-05, newest first. An optional filter is passed as null.
 * {@code scoped} limits the rows to those whose actor works in one of {@code departments}; an unscoped search (an
 * administrator's) still needs a non-empty collection, which is then ignored.
 */
public interface AuditLogReportRepository extends Repository<SystemAuditLog, String> {

    String FROM = "FROM system_audit_log l LEFT JOIN user_account a ON a.user_id = l.actor_id "
            + "LEFT JOIN medical_staff s ON s.account_id = a.user_id ";

    String SCOPE = "(:scoped = FALSE OR EXISTS (SELECT 1 FROM staff_department sd JOIN medical_staff ms "
            + "ON ms.staff_id = sd.staff_id WHERE ms.account_id = l.actor_id AND sd.department_code IN (:departments))) ";

    String FILTERS = "l.action_timestamp >= :start AND l.action_timestamp < :end "
            + "AND (CAST(:actor AS text) IS NULL OR a.user_id = :actor OR a.username = :actor OR s.staff_id = :actor) "
            + "AND (CAST(:action AS text) IS NULL OR l.action_type = :action) "
            + "AND (CAST(:entity AS text) IS NULL OR l.data_entity = :entity) "
            + "AND (CAST(:targetId AS text) IS NULL OR l.target_id = :targetId) "
            + "AND (CAST(:outcome AS text) IS NULL OR l.outcome = :outcome) AND " + SCOPE;

    String COLUMNS = "SELECT l.log_id AS \"logId\", l.action_timestamp AS \"at\", l.actor_id AS \"actorUserId\", "
            + "a.username AS \"actorUsername\", s.staff_id AS \"actorStaffId\", l.action_type AS \"action\", "
            + "l.data_entity AS \"entity\", l.target_id AS \"targetId\", l.outcome AS \"outcome\", "
            + "(l.change_diff IS NOT NULL) AS \"hasDetail\" ";

    interface Row {
        String getLogId();

        Instant getAt();

        String getActorUserId();

        String getActorUsername();

        String getActorStaffId();

        String getAction();

        String getEntity();

        String getTargetId();

        String getOutcome();

        Boolean getHasDetail();
    }

    interface DetailRow extends Row {
        /** The stored change diff as JSON text; null when the entry has none. */
        String getChangeDiff();
    }

    @Query(value = COLUMNS + FROM + "WHERE " + FILTERS + "ORDER BY l.action_timestamp DESC, l.log_id DESC",
            countQuery = "SELECT COUNT(*) " + FROM + "WHERE " + FILTERS, nativeQuery = true)
    Page<Row> search(@Param("start") Instant start, @Param("end") Instant end, @Param("actor") String actor,
                     @Param("action") String action, @Param("entity") String entity,
                     @Param("targetId") String targetId, @Param("outcome") String outcome,
                     @Param("scoped") boolean scoped, @Param("departments") Collection<String> departments,
                     Pageable pageable);

    @Query(value = COLUMNS + ", CAST(l.change_diff AS text) AS \"changeDiff\" " + FROM
            + "WHERE l.log_id = :logId AND " + SCOPE, nativeQuery = true)
    Optional<DetailRow> detail(@Param("logId") String logId, @Param("scoped") boolean scoped,
                               @Param("departments") Collection<String> departments);
}
