package com.awsmonitor.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Async executor configuration.
 *
 * <p>Java 21 virtual threads via {@link Executors#newVirtualThreadPerTaskExecutor()}.
 * This allows hundreds of concurrent AWS SDK calls without exhausting platform threads —
 * each call simply creates a new lightweight virtual thread that blocks on I/O.
 */
@Configuration
public class AsyncConfig implements AsyncConfigurer {

    /**
     * Primary executor — virtual threads (Java 21 Project Loom).
     * Used for all {@code @Async("virtualThreadExecutor")} calls.
     */
    @Bean(name = "virtualThreadExecutor")
    public Executor virtualThreadExecutor() {
        // Virtual thread executor — one thread per task, no pool limit needed
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * Default async executor — bounded thread pool for general background work.
     */
    @Override
    public Executor getAsyncExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(20);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
