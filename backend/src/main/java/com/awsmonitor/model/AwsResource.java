package com.awsmonitor.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Sealed hierarchy of AWS resource types.
 * Using Java 21 sealed classes for exhaustive pattern matching.
 */
public sealed interface AwsResource
        permits AwsResource.Ec2Instance, AwsResource.RdsInstance,
                AwsResource.LambdaFunction, AwsResource.EcsService,
                AwsResource.S3Bucket {

    String resourceId();
    String resourceName();
    String region();
    ResourceStatus status();
    Instant lastUpdated();

    record Ec2Instance(
            String resourceId,
            String resourceName,
            String region,
            ResourceStatus status,
            Instant lastUpdated,
            String instanceType,
            String privateIpAddress,
            String publicIpAddress,
            String vpcId,
            String availabilityZone,
            double cpuUtilization,
            long networkInBytes,
            long networkOutBytes
    ) implements AwsResource {}

    record RdsInstance(
            String resourceId,
            String resourceName,
            String region,
            ResourceStatus status,
            Instant lastUpdated,
            String engine,
            String engineVersion,
            String dbInstanceClass,
            boolean multiAz,
            double cpuUtilization,
            long freeStorageSpace,
            int databaseConnections
    ) implements AwsResource {}

    record LambdaFunction(
            String resourceId,
            String resourceName,
            String region,
            ResourceStatus status,
            Instant lastUpdated,
            String runtime,
            int memorySizeMb,
            int timeoutSeconds,
            long invocationsCount,
            double errorRate,
            double avgDurationMs
    ) implements AwsResource {}

    record EcsService(
            String resourceId,
            String resourceName,
            String region,
            ResourceStatus status,
            Instant lastUpdated,
            String clusterName,
            int desiredCount,
            int runningCount,
            int pendingCount,
            double cpuUtilization,
            double memoryUtilization
    ) implements AwsResource {}

    record S3Bucket(
            String resourceId,
            String resourceName,
            String region,
            ResourceStatus status,
            Instant lastUpdated,
            long sizeBytes,
            long objectCount,
            boolean versioning,
            boolean publicAccess
    ) implements AwsResource {}
}
