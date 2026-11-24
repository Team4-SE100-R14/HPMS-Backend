package com.hpms.config;

import com.hpms.constant.MonitoringConstants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Worker pool of the rule engine. It is bounded: when it is full the saving thread runs the evaluation itself, which
 * slows the sheet down instead of dropping the evaluation or growing without limit.
 */
@Configuration
public class MonitoringConfig {

    public static final String EVALUATION_EXECUTOR = "vitalEvaluationExecutor";

    @Bean(name = EVALUATION_EXECUTOR, destroyMethod = "shutdown")
    public ExecutorService vitalEvaluationExecutor() {
        AtomicInteger counter = new AtomicInteger();
        return new ThreadPoolExecutor(
                MonitoringConstants.EVALUATION_POOL_CORE, MonitoringConstants.EVALUATION_POOL_MAX,
                60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(MonitoringConstants.EVALUATION_QUEUE_SIZE),
                runnable -> {
                    Thread thread = new Thread(runnable, MonitoringConstants.EVALUATION_THREAD_PREFIX
                            + counter.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
    }
}
