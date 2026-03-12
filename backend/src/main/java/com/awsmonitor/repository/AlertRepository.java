package com.awsmonitor.repository;

import com.awsmonitor.model.Alert;
import com.awsmonitor.model.Alert.AlertStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface AlertRepository extends JpaRepository<Alert, UUID> {

    List<Alert> findByAlertStatusOrderByCreatedAtDesc(AlertStatus status);

    List<Alert> findTop50ByOrderByCreatedAtDesc();

    boolean existsByResourceIdAndMetricNameAndAlertStatus(
            String resourceId, String metricName, AlertStatus status);

    @Query("SELECT COUNT(a) FROM Alert a WHERE a.alertStatus = 'ACTIVE'")
    long countActive();

    @Query("SELECT a FROM Alert a WHERE a.createdAt >= :since ORDER BY a.createdAt DESC")
    List<Alert> findRecentAlerts(Instant since);
}
