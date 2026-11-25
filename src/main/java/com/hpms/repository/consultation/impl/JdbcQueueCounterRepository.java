package com.hpms.repository.consultation.impl;

import com.hpms.repository.consultation.QueueCounterRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;

/**
 * {@link QueueCounterRepository} in plain SQL. It is not a Spring Data repository because the table is not an entity
 * and the operation does not fit JPQL: "create the day's counter or add one to it, and give back the new value" is one
 * PostgreSQL statement ({@code INSERT ... ON CONFLICT DO UPDATE ... RETURNING}). Done as separate create, update and
 * read steps it would need a second transaction for the first use of a day, and leave a gap between steps for another
 * request to slip into.
 */
@Repository
public class JdbcQueueCounterRepository implements QueueCounterRepository {

    /**
     * A concurrent caller queues on the row lock and then increments the latest value; the lock is kept until the
     * caller's transaction ends.
     */
    private static final String NEXT_NUMBER = """
            INSERT INTO queue_counter (department_code, queue_date, last_number)
            VALUES (?, ?, 1)
            ON CONFLICT (department_code, queue_date)
            DO UPDATE SET last_number = queue_counter.last_number + 1
            RETURNING last_number
            """;

    private final JdbcTemplate jdbc;

    public JdbcQueueCounterRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int nextQueueNumber(String departmentCode, LocalDate day) {
        Integer number = jdbc.queryForObject(NEXT_NUMBER, Integer.class, departmentCode, Date.valueOf(day));
        if (number == null) {
            throw new IllegalStateException("The queue counter returned no number");
        }
        return number;
    }
}
