package cloudwise_backend.analytics.orchestration.dto;

/**
 * Summarizes persisted data availability for a given AWS connection.
 */
public record DataAvailabilitySummary(
        boolean hasCostData,
        int costRecordCount,
        int distinctServiceGroups,
        boolean hasResourceInventory,
        int resourceCount,
        boolean hasMetricTelemetry,
        int metricRecordCount,
        String summaryMessage
) {
}
