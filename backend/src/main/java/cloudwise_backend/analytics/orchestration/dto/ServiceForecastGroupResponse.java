package cloudwise_backend.analytics.orchestration.dto;

import cloudwise_backend.analytics.forecasting.ForecastResult;

/**
 * Cost forecast result isolated to a single (service, currency) group.
 */
public record ServiceForecastGroupResponse(
        String service,
        String currency,
        int observationCount,
        ForecastResult forecast
) {
}
