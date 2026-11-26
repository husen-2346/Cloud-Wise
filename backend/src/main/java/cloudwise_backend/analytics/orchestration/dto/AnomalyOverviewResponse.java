package cloudwise_backend.analytics.orchestration.dto;

import cloudwise_backend.analytics.anomaly.DetectionStatus;

import java.time.Instant;
import java.util.List;

/**
 * Response DTO for anomaly detection across all service/currency groups of a connection.
 */
public record AnomalyOverviewResponse(
        Long connectionId,
        String accountId,
        Instant analyzedAt,
        DetectionStatus overallStatus,
        int totalAnomalies,
        DataAvailabilitySummary dataAvailability,
        List<ServiceAnomalyGroupResponse> serviceGroups,
        String message
) {
    public AnomalyOverviewResponse {
        serviceGroups = serviceGroups == null ? List.of() : List.copyOf(serviceGroups);
    }
}
