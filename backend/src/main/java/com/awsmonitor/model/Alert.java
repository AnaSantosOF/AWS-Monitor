package com.awsmonitor.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "alerts", indexes = {
        @Index(name = "idx_alerts_resource_id", columnList = "resourceId"),
        @Index(name = "idx_alerts_severity", columnList = "severity"),
        @Index(name = "idx_alerts_created_at", columnList = "createdAt")
})
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class Alert {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String resourceId;

    @Column(nullable = false)
    private String resourceType;

    @Column(nullable = false)
    private String region;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private AlertSeverity severity;

    @Column(nullable = false, length = 512)
    private String message;

    @Column(nullable = false)
    private String metricName;

    @Column(nullable = false)
    private double metricValue;

    @Column(nullable = false)
    private double threshold;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private AlertStatus alertStatus;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant resolvedAt;

    private String acknowledgedBy;

    public enum AlertSeverity {
        CRITICAL, HIGH, MEDIUM, LOW, INFO
    }

    public enum AlertStatus {
        ACTIVE, ACKNOWLEDGED, RESOLVED, SUPPRESSED
    }
}
