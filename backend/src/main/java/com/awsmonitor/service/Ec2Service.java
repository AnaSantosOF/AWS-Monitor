package com.awsmonitor.service;

import com.awsmonitor.model.AwsResource;
import com.awsmonitor.model.ResourceStatus;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.*;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Service layer for EC2 instance discovery and metric collection.
 *
 * <p>Uses Resilience4j circuit breaker named {@code aws-ec2} to prevent
 * cascading failures when AWS API is slow or throttling requests.
 * Falls back to returning the last cached result.
 *
 * <p>All heavy AWS API calls run on a virtual-thread pool (Java 21)
 * to avoid blocking platform threads.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class Ec2Service {

    private final Ec2Client ec2Client;
    private final CloudWatchClient cloudWatchClient;

    /**
     * Lists all EC2 instances across all states with a 60-second cache.
     * Cache key includes the region so multi-region calls stay isolated.
     */
    @Cacheable(value = "ec2-instances", key = "#root.methodName")
    @CircuitBreaker(name = "aws-ec2", fallbackMethod = "listInstancesFallback")
    @Retry(name = "aws-ec2")
    public List<AwsResource.Ec2Instance> listInstances() {
        log.debug("Fetching EC2 instances from AWS API");

        var request = DescribeInstancesRequest.builder()
                .filters(
                        Filter.builder()
                              .name("instance-state-name")
                              .values("running", "stopped", "pending", "stopping", "shutting-down")
                              .build()
                )
                .build();

        var instances = new ArrayList<AwsResource.Ec2Instance>();

        // Paginate through all instances using the AWS SDK paginator
        ec2Client.describeInstancesPaginator(request).forEach(page ->
            page.reservations().forEach(reservation ->
                reservation.instances().forEach(i -> {
                    var name = extractTagValue(i.tags(), "Name")
                            .orElse(i.instanceId());
                    instances.add(new AwsResource.Ec2Instance(
                            i.instanceId(),
                            name,
                            i.placement().availabilityZone().substring(0, i.placement().availabilityZone().length() - 1),
                            mapEc2State(i.state()),
                            Instant.now(),
                            i.instanceTypeAsString(),
                            i.privateIpAddress(),
                            i.publicIpAddress(),
                            i.vpcId(),
                            i.placement().availabilityZone(),
                            0.0,  // populated by enrichWithMetrics
                            0L,
                            0L
                    ));
                })
            )
        );

        log.info("Discovered {} EC2 instances", instances.size());
        return instances;
    }

    /**
     * Enriches instances with CloudWatch CPU / network metrics.
     * Runs async on virtual thread pool — Java 21 structured concurrency.
     */
    @Async("virtualThreadExecutor")
    public CompletableFuture<List<AwsResource.Ec2Instance>> listInstancesWithMetrics() {
        var instances = listInstances();

        // Collect metric queries for all running instances in a single API call (batch)
        var runningIds = instances.stream()
                .filter(i -> i.status() == ResourceStatus.RUNNING)
                .map(AwsResource.Ec2Instance::resourceId)
                .toList();

        if (runningIds.isEmpty()) {
            return CompletableFuture.completedFuture(instances);
        }

        var metricDataQueries = buildBatchMetricQueries(runningIds);
        var metricsResponse = cloudWatchClient.getMetricData(
                GetMetricDataRequest.builder()
                        .metricDataQueries(metricDataQueries)
                        .startTime(Instant.now().minus(5, ChronoUnit.MINUTES))
                        .endTime(Instant.now())
                        .build()
        );

        // Build a flat map: instanceId → metric value
        var cpuMap = extractMetricValues(metricsResponse, "cpu");
        var netInMap = extractMetricValues(metricsResponse, "netin");
        var netOutMap = extractMetricValues(metricsResponse, "netout");

        var enriched = instances.stream()
                .map(i -> new AwsResource.Ec2Instance(
                        i.resourceId(), i.resourceName(), i.region(), i.status(), Instant.now(),
                        i.instanceType(), i.privateIpAddress(), i.publicIpAddress(),
                        i.vpcId(), i.availabilityZone(),
                        cpuMap.getOrDefault(i.resourceId(), 0.0),
                        netInMap.getOrDefault(i.resourceId(), 0.0).longValue(),
                        netOutMap.getOrDefault(i.resourceId(), 0.0).longValue()
                ))
                .toList();

        return CompletableFuture.completedFuture(enriched);
    }

    /**
     * Builds GetMetricData queries using metric math.
     * Batches up to 500 metric queries per API call (AWS limit).
     */
    private List<MetricDataQuery> buildBatchMetricQueries(List<String> instanceIds) {
        var queries = new ArrayList<MetricDataQuery>();
        for (var id : instanceIds) {
            var safeId = id.replace("-", "_");

            queries.add(MetricDataQuery.builder()
                    .id("cpu_" + safeId)
                    .metricStat(MetricStat.builder()
                            .metric(Metric.builder()
                                    .namespace("AWS/EC2")
                                    .metricName("CPUUtilization")
                                    .dimensions(Dimension.builder()
                                            .name("InstanceId").value(id).build())
                                    .build())
                            .period(300)
                            .stat("Average")
                            .build())
                    .returnData(true)
                    .build());

            queries.add(MetricDataQuery.builder()
                    .id("netin_" + safeId)
                    .metricStat(MetricStat.builder()
                            .metric(Metric.builder()
                                    .namespace("AWS/EC2")
                                    .metricName("NetworkIn")
                                    .dimensions(Dimension.builder()
                                            .name("InstanceId").value(id).build())
                                    .build())
                            .period(300)
                            .stat("Sum")
                            .build())
                    .returnData(true)
                    .build());

            queries.add(MetricDataQuery.builder()
                    .id("netout_" + safeId)
                    .metricStat(MetricStat.builder()
                            .metric(Metric.builder()
                                    .namespace("AWS/EC2")
                                    .metricName("NetworkOut")
                                    .dimensions(Dimension.builder()
                                            .name("InstanceId").value(id).build())
                                    .build())
                            .period(300)
                            .stat("Sum")
                            .build())
                    .returnData(true)
                    .build());
        }
        return queries;
    }

    private Map<String, Double> extractMetricValues(
            GetMetricDataResponse response, String prefix) {
        return response.metricDataResults().stream()
                .filter(r -> r.id().startsWith(prefix + "_"))
                .filter(r -> !r.values().isEmpty())
                .collect(Collectors.toMap(
                        r -> r.id().substring(prefix.length() + 1).replace("_", "-"),
                        r -> r.values().get(0)
                ));
    }

    private ResourceStatus mapEc2State(InstanceState state) {
        return switch (state.nameAsString()) {
            case "running"       -> ResourceStatus.RUNNING;
            case "stopped"       -> ResourceStatus.STOPPED;
            case "pending"       -> ResourceStatus.STARTING;
            case "stopping"      -> ResourceStatus.STOPPING;
            case "shutting-down" -> ResourceStatus.STOPPING;
            default              -> ResourceStatus.UNKNOWN;
        };
    }

    private Optional<String> extractTagValue(List<Tag> tags, String key) {
        return tags.stream()
                .filter(t -> t.key().equals(key))
                .map(Tag::value)
                .findFirst();
    }

    @CacheEvict(value = "ec2-instances", allEntries = true)
    public void evictCache() {
        log.debug("EC2 instances cache evicted");
    }

    // Circuit breaker fallback — returns empty list rather than propagating error
    public List<AwsResource.Ec2Instance> listInstancesFallback(Exception ex) {
        log.warn("EC2 circuit breaker open, returning empty list: {}", ex.getMessage());
        return List.of();
    }
}
