package cloudwise_backend.analytics.anomaly;

/**
 * Status of an anomaly detection evaluation for a daily cost observation.
 */
public enum DetectionStatus {
    /**
     * Sufficient historical baseline observations were available,
     * and statistical analysis was performed.
     */
    EVALUATED,

    /**
     * Fewer than the minimum required historical observations were found
     * in the baseline window. Statistical analysis could not be established.
     */
    INSUFFICIENT_DATA
}
