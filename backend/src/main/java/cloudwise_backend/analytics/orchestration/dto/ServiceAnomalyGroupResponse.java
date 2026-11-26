package cloudwise_backend.analytics.orchestration.dto;

import cloudwise_backend.analytics.anomaly.AnomalyEvaluation;
import cloudwise_backend.analytics.anomaly.DetectionStatus;

import java.util.List;

/**
 * Anomaly detection results isolated to a single (service, currency) group.
 */
public record ServiceAnomalyGroupResponse(
        String service,
        String currency,
        int observationCount,
        DetectionStatus status,
        int anomalyCount,
        List<AnomalyEvaluation> evaluations,
        String message
) {
    public ServiceAnomalyGroupResponse {
        evaluations = evaluations == null ? List.of() : List.copyOf(evaluations);
    }
}
