package com.awsmonitor.service;

import com.awsmonitor.model.Alert;
import com.awsmonitor.model.Alert.AlertSeverity;
import com.awsmonitor.model.Alert.AlertStatus;
import com.awsmonitor.model.AwsResource;
import com.awsmonitor.repository.AlertRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Alert evaluation engine.
 *
 * <p>Evaluates metrics from discovered resources against configurable thresholds.
 * When a threshold is breached, persists an {@link Alert} and pushes it via
 * WebSocket to all subscribed frontends.
 *
 * <p>Threshold rules are defined as a static map for simplicity —
 * in production, these would be stored in the DB and editable per user.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AlertService {

    private final AlertRepository alertRepository;
    private final SimpMessagingTemplate messagingTemplate;

    // Threshold definitions: metric -> (threshold, severity, description template)
    record ThresholdRule(double threshold, AlertSeverity severity, String messageTemplate) {}

    private static final Map<String, ThresholdRule> EC2_RULES = Map.of(
        "CPUUtilization", new ThresholdRule(85.0, AlertSeverity.HIGH,
                "EC2 instance %s CPU at %.1f%% (threshold: 85%%)"),
        "CPUUtilization_critical", new ThresholdRule(95.0, AlertSeverity.CRITICAL,
                "EC2 instance %s CPU CRITICAL at %.1f%%")
    );

    private static final Map<String, ThresholdRule> RDS_RULES = Map.of(
        "CPUUtilization", new ThresholdRule(80.0, AlertSeverity.HIGH,
                "RDS instance %s CPU at %.1f%%"),
        "DatabaseConnections", new ThresholdRule(500.0, AlertSeverity.MEDIUM,
                "RDS instance %s has %.0f connections (threshold: 500)")
    );

    /**
     * Evaluates all EC2 instances and raises alerts as needed.
     * Called by the scheduler every 60 seconds.
     */
    @Transactional
    public void evaluateEc2Alerts(List<AwsResource.Ec2Instance> instances) {
        instances.forEach(instance -> {
            checkThreshold(instance.resourceId(), "EC2", instance.region(),
                    "CPUUtilization", instance.cpuUtilization(), 85.0,
                    AlertSeverity.HIGH,
                    "EC2 instance %s CPU at %.1f%%".formatted(
                            instance.resourceName(), instance.cpuUtilization()));

            checkThreshold(instance.resourceId(), "EC2", instance.region(),
                    "CPUUtilization", instance.cpuUtilization(), 95.0,
                    AlertSeverity.CRITICAL,
                    "EC2 instance %s CPU CRITICAL at %.1f%%".formatted(
                            instance.resourceName(), instance.cpuUtilization()));
        });
    }

    @Transactional
    public void evaluateRdsAlerts(List<AwsResource.RdsInstance> instances) {
        instances.forEach(instance -> {
            checkThreshold(instance.resourceId(), "RDS", instance.region(),
                    "CPUUtilization", instance.cpuUtilization(), 80.0,
                    AlertSeverity.HIGH,
                    "RDS %s CPU at %.1f%%".formatted(
                            instance.resourceName(), instance.cpuUtilization()));

            checkThreshold(instance.resourceId(), "RDS", instance.region(),
                    "DatabaseConnections", instance.databaseConnections(), 500.0,
                    AlertSeverity.MEDIUM,
                    "RDS %s has %d connections".formatted(
                            instance.resourceName(), instance.databaseConnections()));

            // Alert on low free storage: < 5 GB
            if (instance.freeStorageSpace() < 5L * 1024 * 1024 * 1024) {
                raiseAlert(Alert.builder()
                        .resourceId(instance.resourceId())
                        .resourceType("RDS")
                        .region(instance.region())
                        .severity(AlertSeverity.HIGH)
                        .message("RDS %s free storage below 5 GB: %.2f GB".formatted(
                                instance.resourceName(),
                                instance.freeStorageSpace() / (1024.0 * 1024 * 1024)))
                        .metricName("FreeStorageSpace")
                        .metricValue(instance.freeStorageSpace())
                        .threshold(5L * 1024 * 1024 * 1024)
                        .alertStatus(AlertStatus.ACTIVE)
                        .build());
            }
        });
    }

    @Transactional
    public void evaluateLambdaAlerts(List<AwsResource.LambdaFunction> functions) {
        functions.forEach(fn -> {
            checkThreshold(fn.resourceId(), "Lambda", fn.region(),
                    "ErrorRate", fn.errorRate(), 5.0,
                    AlertSeverity.HIGH,
                    "Lambda %s error rate %.1f%%".formatted(fn.resourceName(), fn.errorRate()));

            checkThreshold(fn.resourceId(), "Lambda", fn.region(),
                    "Duration", fn.avgDurationMs(), fn.timeoutSeconds() * 800.0,
                    AlertSeverity.MEDIUM,
                    "Lambda %s approaching timeout: %.0fms avg".formatted(
                            fn.resourceName(), fn.avgDurationMs()));
        });
    }

    private void checkThreshold(String resourceId, String resourceType, String region,
            String metricName, double value, double threshold,
            AlertSeverity severity, String message) {
        if (value > threshold) {
            raiseAlert(Alert.builder()
                    .resourceId(resourceId)
                    .resourceType(resourceType)
                    .region(region)
                    .severity(severity)
                    .message(message)
                    .metricName(metricName)
                    .metricValue(value)
                    .threshold(threshold)
                    .alertStatus(AlertStatus.ACTIVE)
                    .build());
        }
    }

    @Transactional
    public void raiseAlert(Alert alert) {
        // Deduplicate: don't create a duplicate active alert for same resource+metric
        boolean alreadyActive = alertRepository.existsByResourceIdAndMetricNameAndAlertStatus(
                alert.getResourceId(), alert.getMetricName(), AlertStatus.ACTIVE);

        if (!alreadyActive) {
            var saved = alertRepository.save(alert);
            log.info("[ALERT] {} {} {} — {}", alert.getSeverity(), alert.getResourceType(),
                    alert.getResourceId(), alert.getMessage());

            // Push to all WebSocket subscribers
            messagingTemplate.convertAndSend("/topic/alerts", saved);
        }
    }

    @Transactional
    public void acknowledgeAlert(java.util.UUID alertId, String user) {
        alertRepository.findById(alertId).ifPresent(alert -> {
            alert.setAlertStatus(AlertStatus.ACKNOWLEDGED);
            alert.setAcknowledgedBy(user);
            alertRepository.save(alert);
            messagingTemplate.convertAndSend("/topic/alerts", alert);
        });
    }

    @Transactional
    public void resolveAlert(java.util.UUID alertId) {
        alertRepository.findById(alertId).ifPresent(alert -> {
            alert.setAlertStatus(AlertStatus.RESOLVED);
            alert.setResolvedAt(Instant.now());
            alertRepository.save(alert);
            messagingTemplate.convertAndSend("/topic/alerts", alert);
        });
    }

    public List<Alert> getActiveAlerts() {
        return alertRepository.findByAlertStatusOrderByCreatedAtDesc(AlertStatus.ACTIVE);
    }

    public List<Alert> getRecentAlerts(int limit) {
        return alertRepository.findTop50ByOrderByCreatedAtDesc();
    }
}
