package cloudwise_backend.analytics.orchestration.dto;

import java.time.Instant;

/**
 * Combined analytical overview response for a single AWS connection.
 */
public record AnalyticsOverviewResponse(
        Long connectionId,
        String accountId,
        Instant analyzedAt,
        DataAvailabilitySummary dataAvailability,
        AnomalyOverviewResponse anomalies,
        ForecastOverviewResponse forecast,
        RecommendationsOverviewResponse recommendations
) {
}
