package cloudwise_backend.analytics.demo;

import cloudwise_backend.analytics.anomaly.AnomalyDetectionConfig;
import cloudwise_backend.analytics.anomaly.AnomalyDetectionService;
import cloudwise_backend.analytics.anomaly.AnomalyEvaluation;
import cloudwise_backend.analytics.anomaly.DailyCostObservation;
import cloudwise_backend.analytics.anomaly.DetectionStatus;
import cloudwise_backend.analytics.forecasting.CostForecastingService;
import cloudwise_backend.analytics.forecasting.ForecastConfig;
import cloudwise_backend.analytics.forecasting.ForecastMethod;
import cloudwise_backend.analytics.forecasting.ForecastResult;
import cloudwise_backend.analytics.forecasting.ForecastStatus;
import cloudwise_backend.analytics.optimization.OptimizationRecommendation;
import cloudwise_backend.analytics.optimization.OptimizationService;
import cloudwise_backend.analytics.orchestration.dto.*;
import cloudwise_backend.aws.entity.AwsCostRecord;
import cloudwise_backend.aws.entity.AwsMetricRecord;
import cloudwise_backend.aws.entity.AwsResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/**
 * Executes the real CloudWise analytical engines over deterministic in-memory demo fixtures.
 * <p>
 * Completely isolated from PostgreSQL repositories, AWS SDKs, and real customer connections.
 */
@Service
public class DemoAnalyticsService {

    public static final String DATA_SOURCE_LABEL = "DEMO MODE — SYNTHETIC DATA";
    public static final String DISCLAIMER =
            "Simulated AWS telemetry for demonstration. These values are not from a live AWS account.";

    private final DemoAnalyticsFixtureProvider fixtureProvider;
    private final AnomalyDetectionService anomalyDetectionService;
    private final CostForecastingService costForecastingService;
    private final OptimizationService optimizationService;

    public DemoAnalyticsService() {
        this(
                new DemoAnalyticsFixtureProvider(),
                new AnomalyDetectionService(),
                new CostForecastingService(),
                new OptimizationService()
        );
    }

    public DemoAnalyticsService(
            DemoAnalyticsFixtureProvider fixtureProvider,
            AnomalyDetectionService anomalyDetectionService,
            CostForecastingService costForecastingService,
            OptimizationService optimizationService) {
        this.fixtureProvider = fixtureProvider;
        this.anomalyDetectionService = anomalyDetectionService;
        this.costForecastingService = costForecastingService;
        this.optimizationService = optimizationService;
    }

    public DemoAnalyticsResponse getDemoOverview(ForecastMethod forecastMethod, int horizonDays) {
        ForecastMethod effectiveMethod = forecastMethod != null
                ? forecastMethod
                : ForecastMethod.SEASONAL_NAIVE;

        ForecastConfig forecastConfig;
        try {
            forecastConfig = new ForecastConfig(horizonDays);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }

        Instant analyzedAt = Instant.now();
        Map<String, List<DailyCostObservation>> observationsByService =
                fixtureProvider.getCostObservationsByService();
        List<AwsCostRecord> costRecords = fixtureProvider.getCostRecords();
        List<AwsResource> resources = fixtureProvider.getResources();
        List<AwsMetricRecord> metrics = fixtureProvider.getCpuMetrics();

        BigDecimal totalHistoricalCost = costRecords.stream()
                .map(AwsCostRecord::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        DataAvailabilitySummary availability = new DataAvailabilitySummary(
                !costRecords.isEmpty(),
                costRecords.size(),
                observationsByService.size(),
                !resources.isEmpty(),
                resources.size(),
                !metrics.isEmpty(),
                metrics.size(),
                String.format(
                        "Synthetic demo dataset: %d cost record(s) across %d service(s), %d resource(s), %d CPU datapoint(s).",
                        costRecords.size(), observationsByService.size(), resources.size(), metrics.size()
                )
        );

        AnomalyDetectionConfig anomalyConfig = new AnomalyDetectionConfig();
        List<ServiceAnomalyGroupResponse> anomalyGroups = new ArrayList<>();
        List<ServiceForecastGroupResponse> forecastGroups = new ArrayList<>();
        Map<String, List<AnomalyEvaluation>> anomaliesByService = new LinkedHashMap<>();
        List<DemoAnalyticsResponse.DemoServiceCostHistory> historicalSeries = new ArrayList<>();

        int totalAnomalies = 0;
        boolean anyAnomalyEvaluated = false;
        boolean anyForecasted = false;

        for (Map.Entry<String, List<DailyCostObservation>> entry : observationsByService.entrySet()) {
            String service = entry.getKey();
            List<DailyCostObservation> obs = entry.getValue();
            String currency = DemoAnalyticsFixtureProvider.DEMO_CURRENCY;

            historicalSeries.add(new DemoAnalyticsResponse.DemoServiceCostHistory(service, currency, obs));

            List<AnomalyEvaluation> evaluations = anomalyDetectionService.analyze(obs, anomalyConfig);
            boolean groupEval = evaluations.stream().anyMatch(e -> e.status() == DetectionStatus.EVALUATED);
            int groupAnomalyCount = (int) evaluations.stream().filter(AnomalyEvaluation::isAnomaly).count();
            if (groupEval) {
                anyAnomalyEvaluated = true;
            }
            totalAnomalies += groupAnomalyCount;
            anomaliesByService.put(service, evaluations);

            anomalyGroups.add(new ServiceAnomalyGroupResponse(
                    service,
                    currency,
                    obs.size(),
                    groupEval ? DetectionStatus.EVALUATED : DetectionStatus.INSUFFICIENT_DATA,
                    groupAnomalyCount,
                    evaluations,
                    String.format("Evaluated %d synthetic observation(s); detected %d anomaly(s).",
                            obs.size(), groupAnomalyCount)
            ));

            ForecastResult forecastResult = costForecastingService.forecast(obs, effectiveMethod, forecastConfig);
            if (forecastResult.status() == ForecastStatus.FORECASTED) {
                anyForecasted = true;
            }
            forecastGroups.add(new ServiceForecastGroupResponse(
                    service,
                    currency,
                    obs.size(),
                    forecastResult
            ));
        }

        List<OptimizationRecommendation> recommendations = optimizationService.generateRecommendations(
                resources, metrics, costRecords, anomaliesByService);

        AnomalyOverviewResponse anomalyOverview = new AnomalyOverviewResponse(
                0L,
                DemoAnalyticsFixtureProvider.DEMO_ACCOUNT_ID,
                analyzedAt,
                anyAnomalyEvaluated ? DetectionStatus.EVALUATED : DetectionStatus.INSUFFICIENT_DATA,
                totalAnomalies,
                availability,
                anomalyGroups,
                String.format("Analyzed %d synthetic service group(s); %d anomaly(s) detected.",
                        anomalyGroups.size(), totalAnomalies)
        );

        ForecastOverviewResponse forecastOverview = new ForecastOverviewResponse(
                0L,
                DemoAnalyticsFixtureProvider.DEMO_ACCOUNT_ID,
                analyzedAt,
                anyForecasted ? ForecastStatus.FORECASTED : ForecastStatus.INSUFFICIENT_DATA,
                effectiveMethod,
                horizonDays,
                availability,
                forecastGroups,
                String.format("Generated %s forecasts (horizon=%d days) on synthetic dataset.",
                        effectiveMethod, horizonDays)
        );

        RecommendationsOverviewResponse recOverview = new RecommendationsOverviewResponse(
                0L,
                DemoAnalyticsFixtureProvider.DEMO_ACCOUNT_ID,
                analyzedAt,
                "EVALUATED",
                availability,
                recommendations,
                String.format("Generated %d evidence-based recommendation(s) from synthetic telemetry.",
                        recommendations.size())
        );

        AnalyticsOverviewResponse overview = new AnalyticsOverviewResponse(
                0L,
                DemoAnalyticsFixtureProvider.DEMO_ACCOUNT_ID,
                analyzedAt,
                availability,
                anomalyOverview,
                forecastOverview,
                recOverview
        );

        List<DemoAnalyticsResponse.DemoResourceSummary> resourceSummaries = resources.stream()
                .map(r -> new DemoAnalyticsResponse.DemoResourceSummary(
                        r.getResourceId(),
                        r.getResourceType(),
                        r.getResourceName(),
                        r.getState(),
                        r.getRegion(),
                        r.getAvailabilityZone()
                ))
                .toList();

        return new DemoAnalyticsResponse(
                true,
                "DEMO",
                true,
                true,
                DemoAnalyticsFixtureProvider.DEFAULT_END_DATE,
                DATA_SOURCE_LABEL,
                DISCLAIMER,
                totalHistoricalCost,
                DemoAnalyticsFixtureProvider.DEMO_CURRENCY,
                historicalSeries,
                resourceSummaries,
                overview
        );
    }
}
