package cloudwise_backend.analytics.orchestration.dto;

import cloudwise_backend.analytics.forecasting.ForecastMethod;
import cloudwise_backend.analytics.forecasting.ForecastStatus;

import java.time.Instant;
import java.util.List;

/**
 * Response DTO for cost forecasting across all service/currency groups of a connection.
 */
public record ForecastOverviewResponse(
        Long connectionId,
        String accountId,
        Instant analyzedAt,
        ForecastStatus overallStatus,
        ForecastMethod method,
        int horizonDays,
        DataAvailabilitySummary dataAvailability,
        List<ServiceForecastGroupResponse> serviceGroups,
        String message
) {
    public ForecastOverviewResponse {
        serviceGroups = serviceGroups == null ? List.of() : List.copyOf(serviceGroups);
    }
}
