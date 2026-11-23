package com.mycompany.myapp.config;

import com.mycompany.myapp.multitenancy.TenantContext;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.aop.interceptor.SimpleAsyncUncaughtExceptionHandler;
import org.springframework.boot.autoconfigure.task.TaskExecutionProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import tech.jhipster.async.ExceptionHandlingAsyncTaskExecutor;

@Configuration
@EnableAsync
@EnableScheduling
@Profile("!testdev & !testprod")
public class AsyncConfiguration implements AsyncConfigurer {

    private static final Logger LOG = LoggerFactory.getLogger(AsyncConfiguration.class);

    private final TaskExecutionProperties taskExecutionProperties;

    public AsyncConfiguration(TaskExecutionProperties taskExecutionProperties) {
        this.taskExecutionProperties = taskExecutionProperties;
    }

    @Override
    @Bean(name = "taskExecutor")
    public Executor getAsyncExecutor() {
        LOG.debug("Creating Async Task Executor");
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(taskExecutionProperties.getPool().getCoreSize());
        executor.setMaxPoolSize(taskExecutionProperties.getPool().getMaxSize());
        executor.setQueueCapacity(taskExecutionProperties.getPool().getQueueCapacity());
        executor.setThreadNamePrefix(taskExecutionProperties.getThreadNamePrefix());
        executor.setTaskDecorator(this::withTenantContext);
        return new ExceptionHandlingAsyncTaskExecutor(executor);
    }

    @Bean(name = "analysisExecutor")
    public Executor analysisExecutor() {
        var executor = new ThreadPoolTaskExecutor();

        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("analysis-");
        executor.setTaskDecorator(this::withTenantContext);

        executor.initialize();

        return executor;
    }

    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return new SimpleAsyncUncaughtExceptionHandler();
    }

    private Runnable withTenantContext(Runnable task) {
        // Capture the tenant on the submitting thread.
        String capturedTenant = TenantContext.hasTenant() ? TenantContext.getTenantIdentifier() : null;

        return () -> {
            String previousTenant = TenantContext.hasTenant() ? TenantContext.getTenantIdentifier() : null;

            try {
                TenantContext.clear();

                if (capturedTenant != null) {
                    TenantContext.setTenantId(UUID.fromString(capturedTenant));
                }

                task.run();
            } finally {
                TenantContext.clear();

                if (previousTenant != null) {
                    TenantContext.setTenantId(UUID.fromString(previousTenant));
                }
            }
        };
    }
}
