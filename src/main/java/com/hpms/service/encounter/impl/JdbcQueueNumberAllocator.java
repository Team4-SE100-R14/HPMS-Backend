package com.hpms.service.encounter.impl;

import com.hpms.service.encounter.QueueNumberAllocator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;

@Component
public class JdbcQueueNumberAllocator implements QueueNumberAllocator {

    /**
     * One statement creates the day's counter or adds one to it, so there is no gap between reading and writing for
     * another request to slip into. A concurrent caller queues on the row lock and then increments the latest value;
     * the lock is kept until the caller's transaction ends.
     */
    private static final String NEXT_NUMBER = """
            INSERT INTO queue_counter (department_code, queue_date, last_number)
            VALUES (?, ?, 1)
            ON CONFLICT (department_code, queue_date)
            DO UPDATE SET last_number = queue_counter.last_number + 1
            RETURNING last_number
            """;

    private final JdbcTemplate jdbc;

    public JdbcQueueNumberAllocator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int next(String departmentCode, LocalDate day) {
        Integer number = jdbc.queryForObject(NEXT_NUMBER, Integer.class, departmentCode, Date.valueOf(day));
        if (number == null) {
            throw new IllegalStateException("The queue counter returned no number");
        }
        return number;
    }
}
