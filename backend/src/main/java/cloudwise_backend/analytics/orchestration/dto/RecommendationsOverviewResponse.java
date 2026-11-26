package cloudwise_backend.analytics.orchestration.dto;

import cloudwise_backend.analytics.optimization.OptimizationRecommendation;

import java.time.Instant;
import java.util.List;

/**
 * Response DTO for evidence-based optimization recommendations of a connection.
 */
public record RecommendationsOverviewResponse(
        Long connectionId,
        String accountId,
        Instant analyzedAt,
        String evaluationStatus,
        DataAvailabilitySummary dataAvailability,
        List<OptimizationRecommendation> recommendations,
        String message
) {
    public RecommendationsOverviewResponse {
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
    }
}
