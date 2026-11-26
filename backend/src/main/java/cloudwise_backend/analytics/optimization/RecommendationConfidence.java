package cloudwise_backend.analytics.optimization;

/**
 * Indicates whether available evidence directly confirms the stated condition
 * or requires further human/workload investigation.
 */
public enum RecommendationConfidence {
    /**
     * The available evidence directly supports the recommendation and its stated condition.
     */
    VERIFIED,

    /**
     * Evidence suggests a possible optimization opportunity, but additional checks are needed.
     */
    INVESTIGATION_REQUIRED
}
