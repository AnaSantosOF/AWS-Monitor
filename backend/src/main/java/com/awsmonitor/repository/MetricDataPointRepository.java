package com.awsmonitor.repository;

import com.awsmonitor.model.MetricDataPoint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface MetricDataPointRepository extends JpaRepository<MetricDataPoint, UUID> {

    List<MetricDataPoint> findByResourceIdAndMetricNameAndTimestampBetweenOrderByTimestampAsc(
            String resourceId, String metricName, Instant from, Instant to);

    @Query("SELECT m FROM MetricDataPoint m WHERE m.resourceId = :resourceId " +
           "AND m.metricName = :metricName ORDER BY m.timestamp DESC LIMIT :limit")
    List<MetricDataPoint> findLatestByResourceAndMetric(
            String resourceId, String metricName, int limit);

    void deleteByTimestampBefore(Instant cutoff);
}
