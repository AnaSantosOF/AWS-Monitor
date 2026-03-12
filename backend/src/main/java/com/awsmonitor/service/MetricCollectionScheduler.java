package com.awsmonitor.service;

import com.awsmonitor.model.AwsResource;
import com.awsmonitor.model.MetricDataPoint;
import com.awsmonitor.repository.MetricDataPointRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Scheduled metric collection service.
 *
 * <p>Runs every 60 seconds to:
 * <ol>
 *   <li>Scan all resource types (EC2, RDS, Lambda, ECS, S3)
 *   <li>Store metric data points for time-series charts
 *   <li>Evaluate alert thresholds
 *   <li>Broadcast real-time updates via WebSocket
 * </ol>
 *
 * <p>Uses virtual threads ({@code @Async("virtualThreadExecutor")}) for
 * concurrent collection across services without blocking platform threads.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MetricCollectionScheduler {

    private final Ec2Service ec2Service;
    private final AlertService alertService;
    private final MetricDataPointRepository metricRepository;
    private final SimpMessagingTemplate messagingTemplate;

    /**
     * Main collection cycle — every 60 seconds.
     * {@code fixedDelay} ensures at least 60 s between completions
     * (prevents overlap if a cycle takes longer than expected).
     */
    @Scheduled(fixedDelayString = "${monitor.collection-interval-ms:60000}",
               initialDelayString = "${monitor.initial-delay-ms:5000}")
    public void collectMetrics() {
        log.debug("Starting metric collection cycle");
        var cycleStart = Instant.now();

        try {
            // Kick off all resource scans concurrently
            var ec2Future = ec2Service.listInstancesWithMetrics();

            // Wait for all futures
            var instances = ec2Future.join();

            // Persist metric snapshots
            persistEc2Metrics(instances);

            // Evaluate alerts
            alertService.evaluateEc2Alerts(instances);

            // Broadcast resource summary to WebSocket
            var summary = buildResourceSummary(instances);
            messagingTemplate.convertAndSend("/topic/resources", summary);
            messagingTemplate.convertAndSend("/topic/metrics", buildMetricUpdate(instances));

            var duration = Instant.now().toEpochMilli() - cycleStart.toEpochMilli();
            log.info("Metric collection cycle completed in {}ms — {} EC2 instances",
                    duration, instances.size());

        } catch (Exception ex) {
            log.error("Metric collection cycle failed", ex);
        }
    }

    private void persistEc2Metrics(List<AwsResource.Ec2Instance> instances) {
        var points = new ArrayList<MetricDataPoint>();
        var now = Instant.now();

        instances.forEach(i -> {
            points.add(MetricDataPoint.builder()
                    .resourceId(i.resourceId())
                    .metricName("CPUUtilization")
                    .value(i.cpuUtilization())
                    .unit("Percent")
                    .timestamp(now)
                    .namespace("AWS/EC2")
                    .build());

            points.add(MetricDataPoint.builder()
                    .resourceId(i.resourceId())
                    .metricName("NetworkIn")
                    .value(i.networkInBytes())
                    .unit("Bytes")
                    .timestamp(now)
                    .namespace("AWS/EC2")
                    .build());

            points.add(MetricDataPoint.builder()
                    .resourceId(i.resourceId())
                    .metricName("NetworkOut")
                    .value(i.networkOutBytes())
                    .unit("Bytes")
                    .timestamp(now)
                    .namespace("AWS/EC2")
                    .build());
        });

        metricRepository.saveAll(points);
    }

    private ResourceSummaryMessage buildResourceSummary(List<AwsResource.Ec2Instance> instances) {
        long running = instances.stream().filter(i -> i.status().isHealthy()).count();
        long degraded = instances.stream().filter(i -> i.status().requiresAttention()).count();
        double avgCpu = instances.stream()
                .mapToDouble(AwsResource.Ec2Instance::cpuUtilization)
                .average().orElse(0.0);

        return new ResourceSummaryMessage(instances, running, degraded, avgCpu, Instant.now());
    }

    private MetricUpdateMessage buildMetricUpdate(List<AwsResource.Ec2Instance> instances) {
        return new MetricUpdateMessage(instances.stream()
                .map(i -> new InstanceMetricSnapshot(
                        i.resourceId(), i.resourceName(),
                        i.cpuUtilization(), i.networkInBytes(), i.networkOutBytes()))
                .toList(), Instant.now());
    }

    // Message records — serialised as JSON for WebSocket consumers
    public record ResourceSummaryMessage(
            List<AwsResource.Ec2Instance> instances,
            long runningCount,
            long degradedCount,
            double avgCpuPercent,
            Instant collectedAt
    ) {}

    public record MetricUpdateMessage(
            List<InstanceMetricSnapshot> snapshots,
            Instant collectedAt
    ) {}

    public record InstanceMetricSnapshot(
            String instanceId,
            String instanceName,
            double cpuUtilization,
            long networkInBytes,
            long networkOutBytes
    ) {}
}
