package com.awsmonitor.controller;

import com.awsmonitor.model.Alert;
import com.awsmonitor.model.AwsResource;
import com.awsmonitor.service.AlertService;
import com.awsmonitor.service.Ec2Service;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * REST API — Infrastructure resources and alerts.
 *
 * <p>All endpoints return clean JSON, errors use RFC 7807 Problem Details.
 *
 * <pre>
 * GET  /api/v1/resources/ec2            List EC2 instances
 * GET  /api/v1/resources/ec2/{id}       Get single EC2 instance
 * GET  /api/v1/resources/summary        Dashboard summary counts
 * GET  /api/v1/alerts                   List alerts (filterable)
 * POST /api/v1/alerts/{id}/acknowledge  Acknowledge an alert
 * POST /api/v1/alerts/{id}/resolve      Resolve an alert
 * GET  /api/v1/health                   Service health check
 * </pre>
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Validated
@Slf4j
@CrossOrigin(origins = "*")
public class ResourceController {

    private final Ec2Service ec2Service;
    private final AlertService alertService;

    // ── EC2 ─────────────────────────────────────────────────────────────────

    @GetMapping("/resources/ec2")
    public CompletableFuture<ResponseEntity<List<AwsResource.Ec2Instance>>> listEc2Instances(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String region) {

        return ec2Service.listInstancesWithMetrics()
                .thenApply(instances -> {
                    var filtered = instances.stream()
                            .filter(i -> status == null || i.status().name().equalsIgnoreCase(status))
                            .filter(i -> region == null || i.region().equalsIgnoreCase(region))
                            .toList();
                    return ResponseEntity.ok(filtered);
                });
    }

    @GetMapping("/resources/ec2/{instanceId}")
    public CompletableFuture<ResponseEntity<AwsResource.Ec2Instance>> getEc2Instance(
            @PathVariable String instanceId) {

        return ec2Service.listInstancesWithMetrics()
                .thenApply(instances -> instances.stream()
                        .filter(i -> i.resourceId().equals(instanceId))
                        .findFirst()
                        .map(ResponseEntity::ok)
                        .orElse(ResponseEntity.notFound().build()));
    }

    // ── Dashboard summary ────────────────────────────────────────────────────

    @GetMapping("/resources/summary")
    public CompletableFuture<ResponseEntity<DashboardSummary>> getDashboardSummary() {
        return ec2Service.listInstancesWithMetrics()
                .thenApply(instances -> {
                    long total = instances.size();
                    long running = instances.stream().filter(i -> i.status().isHealthy()).count();
                    long degraded = instances.stream().filter(i -> i.status().requiresAttention()).count();
                    long stopped = instances.stream()
                            .filter(i -> i.status().name().equals("STOPPED")).count();
                    double avgCpu = instances.stream()
                            .mapToDouble(AwsResource.Ec2Instance::cpuUtilization)
                            .average().orElse(0.0);
                    long activeAlerts = alertService.getActiveAlerts().size();

                    return ResponseEntity.ok(new DashboardSummary(
                            total, running, degraded, stopped, avgCpu, activeAlerts));
                });
    }

    // ── Alerts ───────────────────────────────────────────────────────────────

    @GetMapping("/alerts")
    public ResponseEntity<List<Alert>> listAlerts(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {

        var alerts = status != null
                ? alertService.getActiveAlerts()
                : alertService.getRecentAlerts(limit);

        return ResponseEntity.ok(alerts);
    }

    @PostMapping("/alerts/{alertId}/acknowledge")
    public ResponseEntity<Void> acknowledgeAlert(
            @PathVariable UUID alertId,
            @RequestParam(defaultValue = "system") String user) {

        alertService.acknowledgeAlert(alertId, user);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/alerts/{alertId}/resolve")
    public ResponseEntity<Void> resolveAlert(@PathVariable UUID alertId) {
        alertService.resolveAlert(alertId);
        return ResponseEntity.noContent().build();
    }

    // ── Health ───────────────────────────────────────────────────────────────

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "aws-monitor"));
    }

    // ── Response DTOs ────────────────────────────────────────────────────────

    public record DashboardSummary(
            long totalInstances,
            long runningInstances,
            long degradedInstances,
            long stoppedInstances,
            double avgCpuPercent,
            long activeAlerts
    ) {}
}
