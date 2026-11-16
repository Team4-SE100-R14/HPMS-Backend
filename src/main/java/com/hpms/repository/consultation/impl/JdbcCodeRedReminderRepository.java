package com.hpms.repository.consultation.impl;

import com.hpms.repository.consultation.CodeRedReminderRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * {@link CodeRedReminderRepository} in plain SQL: "mark and return" is one {@code UPDATE ... RETURNING}, which JPQL
 * cannot express. A second node that runs the same statement waits for the first to commit, then no longer finds the
 * visit unmarked, so a visit is handed out once.
 */
@Repository
public class JdbcCodeRedReminderRepository implements CodeRedReminderRepository {

    private static final String CLAIM = """
            UPDATE clinical_encounter e
               SET identity_reminded_at = ?
              FROM patient p
             WHERE p.patient_id = e.patient_id
               AND e.is_code_red
               AND p.is_temporary
               AND e.identity_reminded_at IS NULL
               AND e.created_at <= ?
            RETURNING e.encounter_id, p.patient_id, p.full_name, e.created_at
            """;

    private final JdbcTemplate jdbc;

    public JdbcCodeRedReminderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<DueIdentity> claimDue(Instant startedBefore, Instant now) {
        return jdbc.query(CLAIM,
                (row, index) -> new DueIdentity(row.getString("encounter_id"), row.getString("patient_id"),
                        row.getString("full_name"), row.getTimestamp("created_at").toInstant()),
                Timestamp.from(now), Timestamp.from(startedBefore));
    }
}
