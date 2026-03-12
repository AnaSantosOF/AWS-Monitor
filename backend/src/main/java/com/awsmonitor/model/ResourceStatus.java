package com.awsmonitor.model;

/**
 * Possible states for any AWS resource.
 * Maps directly to the CSS status-dot colour in the frontend.
 */
public enum ResourceStatus {
    RUNNING,
    STOPPED,
    STARTING,
    STOPPING,
    PENDING,
    DEGRADED,
    ERROR,
    UNKNOWN;

    public boolean isHealthy() {
        return this == RUNNING;
    }

    public boolean requiresAttention() {
        return this == DEGRADED || this == ERROR;
    }
}
