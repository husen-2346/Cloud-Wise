package cloudwise_backend.analytics.demo;

import cloudwise_backend.analytics.anomaly.DailyCostObservation;
import cloudwise_backend.analytics.orchestration.dto.AnalyticsOverviewResponse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Response DTO for isolated Demo Mode analytics, explicitly flagged as synthetic data.
 */
public record DemoAnalyticsResponse(
        boolean demoMode,
        String dataSource,
        boolean synthetic,
        boolean readOnly,
        LocalDate referenceDate,
        String dataSourceLabel,
        String disclaimer,
        BigDecimal totalHistoricalCost,
        String currency,
        List<DemoServiceCostHistory> historicalSeries,
        List<DemoResourceSummary> resources,
        AnalyticsOverviewResponse overview
) {
    public DemoAnalyticsResponse {
        historicalSeries = historicalSeries == null ? List.of() : List.copyOf(historicalSeries);
        resources = resources == null ? List.of() : List.copyOf(resources);
    }

    public record DemoServiceCostHistory(
            String service,
            String currency,
            List<DailyCostObservation> observations
    ) {
        public DemoServiceCostHistory {
            observations = observations == null ? List.of() : List.copyOf(observations);
        }
    }

    public record DemoResourceSummary(
            String resourceId,
            String resourceType,
            String resourceName,
            String state,
            String region,
            String availabilityZone
    ) {
    }
}
