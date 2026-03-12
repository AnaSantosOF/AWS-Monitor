package com.awsmonitor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * AWS Infrastructure Monitor - Spring Boot 3.2 Application
 *
 * <p>Real-time monitoring of AWS resources via CloudWatch metrics,
 * EC2/RDS/Lambda/ECS resource scanning, and WebSocket live updates.
 *
 * <p>Architecture overview:
 * <ul>
 *   <li>REST API layer  : {@code /api/v1/**}
 *   <li>WebSocket layer : {@code /ws/**} (STOMP over SockJS)
 *   <li>Scheduler       : periodic metric collection every 60 s
 *   <li>Circuit breaker : Resilience4j protecting AWS SDK calls
 * </ul>
 */
@SpringBootApplication
@EnableCaching
@EnableAsync
@EnableScheduling
public class AwsMonitorApplication {

    public static void main(String[] args) {
        SpringApplication.run(AwsMonitorApplication.class, args);
    }
}
