package com.awsmonitor.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "metric_data_points",
        indexes = {
                @Index(name = "idx_metrics_resource_metric_time",
                       columnList = "resourceId, metricName, timestamp DESC")
        })
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class MetricDataPoint {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String resourceId;

    @Column(nullable = false)
    private String metricName;

    @Column(nullable = false)
    private double value;

    @Column(nullable = false)
    private String unit;

    @Column(nullable = false)
    private Instant timestamp;

    private String namespace;
}
