package cloudwise_backend.analytics.orchestration;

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
import cloudwise_backend.auth.entity.User;
import cloudwise_backend.auth.repository.UserRepository;
import cloudwise_backend.aws.entity.AwsConnection;
import cloudwise_backend.aws.entity.AwsCostRecord;
import cloudwise_backend.aws.entity.AwsMetricRecord;
import cloudwise_backend.aws.entity.AwsResource;
import cloudwise_backend.aws.repository.AwsConnectionRepository;
import cloudwise_backend.aws.repository.AwsCostRecordRepository;
import cloudwise_backend.aws.repository.AwsMetricRecordRepository;
import cloudwise_backend.aws.repository.AwsResourceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/**
 * Orchestrates persisted AWS cost, resource, and metric data through the
 * anomaly detection, cost forecasting, and optimization recommendation engines.
 * <p>
 * Enforces strict user/connection ownership and partitions cost records by
 * {@code (connectionId, service, currency)} before invoking any analytical engine.
 * Never makes live AWS or AI calls.
 */
@Service
@Transactional(readOnly = true)
public class AnalyticsOrchestrationService {

    private final UserRepository userRepository;
    private final AwsConnectionRepository connectionRepository;
    private final AwsCostRecordRepository costRecordRepository;
    private final AwsResourceRepository resourceRepository;
    private final AwsMetricRecordRepository metricRecordRepository;
    private final AnomalyDetectionService anomalyDetectionService;
    private final CostForecastingService costForecastingService;
    private final OptimizationService optimizationService;

    @Autowired
    public AnalyticsOrchestrationService(
            UserRepository userRepository,
            AwsConnectionRepository connectionRepository,
            AwsCostRecordRepository costRecordRepository,
            AwsResourceRepository resourceRepository,
            AwsMetricRecordRepository metricRecordRepository) {
        this(
                userRepository,
                connectionRepository,
                costRecordRepository,
                resourceRepository,
                metricRecordRepository,
                new AnomalyDetectionService(),
                new CostForecastingService(),
                new OptimizationService()
        );
    }

    public AnalyticsOrchestrationService(
            UserRepository userRepository,
            AwsConnectionRepository connectionRepository,
            AwsCostRecordRepository costRecordRepository,
            AwsResourceRepository resourceRepository,
            AwsMetricRecordRepository metricRecordRepository,
            AnomalyDetectionService anomalyDetectionService,
            CostForecastingService costForecastingService,
            OptimizationService optimizationService) {
        this.userRepository = userRepository;
        this.connectionRepository = connectionRepository;
        this.costRecordRepository = costRecordRepository;
        this.resourceRepository = resourceRepository;
        this.metricRecordRepository = metricRecordRepository;
        this.anomalyDetectionService = anomalyDetectionService;
        this.costForecastingService = costForecastingService;
        this.optimizationService = optimizationService;
    }

    public AnalyticsOverviewResponse getOverview(
            Long connectionId,
            String userEmail,
            ForecastMethod forecastMethod,
            int horizonDays) {

        AwsConnection connection = verifyConnectedAccount(connectionId, userEmail);
        Instant analyzedAt = Instant.now();

        List<AwsCostRecord> costRecords = costRecordRepository.findAllByConnectionId(connectionId);
        List<AwsResource> resources = resourceRepository.findAllByConnectionId(connectionId);
        List<AwsMetricRecord> metricRecords = metricRecordRepository.findAllByConnectionId(connectionId);

        Map<ServiceCurrencyKey, List<DailyCostObservation>> groupedCosts = partitionCostRecords(costRecords);
        DataAvailabilitySummary availability = buildAvailability(costRecords, groupedCosts.size(), resources, metricRecords);

        AnomalyOverviewResponse anomalyResponse = runAnomalyDetection(
                connection, analyzedAt, availability, groupedCosts);

        ForecastOverviewResponse forecastResponse = runForecasting(
                connection, analyzedAt, availability, groupedCosts,
                forecastMethod != null ? forecastMethod : ForecastMethod.SEASONAL_NAIVE,
                horizonDays);

        RecommendationsOverviewResponse recommendationsResponse = runOptimization(
                connection, analyzedAt, availability, resources, metricRecords, costRecords, anomalyResponse);

        return new AnalyticsOverviewResponse(
                connection.getId(),
                connection.getAccountId(),
                analyzedAt,
                availability,
                anomalyResponse,
                forecastResponse,
                recommendationsResponse
        );
    }

    public AnomalyOverviewResponse getAnomalies(Long connectionId, String userEmail) {
        AwsConnection connection = verifyConnectedAccount(connectionId, userEmail);
        Instant analyzedAt = Instant.now();

        List<AwsCostRecord> costRecords = costRecordRepository.findAllByConnectionId(connectionId);
        List<AwsResource> resources = resourceRepository.findAllByConnectionId(connectionId);
        List<AwsMetricRecord> metricRecords = metricRecordRepository.findAllByConnectionId(connectionId);

        Map<ServiceCurrencyKey, List<DailyCostObservation>> groupedCosts = partitionCostRecords(costRecords);
        DataAvailabilitySummary availability = buildAvailability(costRecords, groupedCosts.size(), resources, metricRecords);

        return runAnomalyDetection(connection, analyzedAt, availability, groupedCosts);
    }

    public ForecastOverviewResponse getForecast(
            Long connectionId,
            String userEmail,
            ForecastMethod method,
            int horizonDays) {

        AwsConnection connection = verifyConnectedAccount(connectionId, userEmail);
        Instant analyzedAt = Instant.now();

        List<AwsCostRecord> costRecords = costRecordRepository.findAllByConnectionId(connectionId);
        List<AwsResource> resources = resourceRepository.findAllByConnectionId(connectionId);
        List<AwsMetricRecord> metricRecords = metricRecordRepository.findAllByConnectionId(connectionId);

        Map<ServiceCurrencyKey, List<DailyCostObservation>> groupedCosts = partitionCostRecords(costRecords);
        DataAvailabilitySummary availability = buildAvailability(costRecords, groupedCosts.size(), resources, metricRecords);

        return runForecasting(
                connection, analyzedAt, availability, groupedCosts,
                method != null ? method : ForecastMethod.SEASONAL_NAIVE,
                horizonDays);
    }

    public RecommendationsOverviewResponse getRecommendations(Long connectionId, String userEmail) {
        AwsConnection connection = verifyConnectedAccount(connectionId, userEmail);
        Instant analyzedAt = Instant.now();

        List<AwsCostRecord> costRecords = costRecordRepository.findAllByConnectionId(connectionId);
        List<AwsResource> resources = resourceRepository.findAllByConnectionId(connectionId);
        List<AwsMetricRecord> metricRecords = metricRecordRepository.findAllByConnectionId(connectionId);

        Map<ServiceCurrencyKey, List<DailyCostObservation>> groupedCosts = partitionCostRecords(costRecords);
        DataAvailabilitySummary availability = buildAvailability(costRecords, groupedCosts.size(), resources, metricRecords);

        AnomalyOverviewResponse anomalyResponse = runAnomalyDetection(
                connection, analyzedAt, availability, groupedCosts);

        return runOptimization(
                connection, analyzedAt, availability, resources, metricRecords, costRecords, anomalyResponse);
    }

    private AwsConnection verifyConnectedAccount(Long connectionId, String userEmail) {
        if (connectionId == null || connectionId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid AWS connection ID.");
        }
        if (userEmail == null || userEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user identity is required.");
        }

        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Authenticated user not found."));

        AwsConnection connection = connectionRepository.findByIdAndUserId(connectionId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "AWS connection not found."));

        if (!"CONNECTED".equalsIgnoreCase(connection.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "AWS connection must be in CONNECTED state to run analytics (current: " + connection.getStatus() + ")."
            );
        }

        return connection;
    }

    /**
     * Partitions persisted cost records strictly by (service, currency) for this connection
     * and sorts each group's observations chronologically without zero-filling missing dates.
     */
    private Map<ServiceCurrencyKey, List<DailyCostObservation>> partitionCostRecords(List<AwsCostRecord> costRecords) {
        Map<ServiceCurrencyKey, List<DailyCostObservation>> grouped = new TreeMap<>(
                Comparator.comparing(ServiceCurrencyKey::service).thenComparing(ServiceCurrencyKey::currency)
        );

        for (AwsCostRecord record : costRecords) {
            if (record == null
                    || record.getService() == null || record.getService().isBlank()
                    || record.getCostDate() == null
                    || record.getAmount() == null
                    || record.getCurrency() == null || record.getCurrency().isBlank()) {
                continue;
            }
            ServiceCurrencyKey key = new ServiceCurrencyKey(
                    record.getService().trim(),
                    record.getCurrency().trim().toUpperCase(Locale.ROOT)
            );
            grouped.computeIfAbsent(key, k -> new ArrayList<>())
                    .add(new DailyCostObservation(record.getCostDate(), record.getAmount(), key.currency()));
        }

        for (List<DailyCostObservation> list : grouped.values()) {
            list.sort(Comparator.comparing(DailyCostObservation::date));
        }

        return grouped;
    }

    private AnomalyOverviewResponse runAnomalyDetection(
            AwsConnection connection,
            Instant analyzedAt,
            DataAvailabilitySummary availability,
            Map<ServiceCurrencyKey, List<DailyCostObservation>> groupedCosts) {

        if (groupedCosts.isEmpty()) {
            return new AnomalyOverviewResponse(
                    connection.getId(),
                    connection.getAccountId(),
                    analyzedAt,
                    DetectionStatus.INSUFFICIENT_DATA,
                    0,
                    availability,
                    List.of(),
                    "No persisted cost records found for this connection. Sync Cost Explorer data first."
            );
        }

        AnomalyDetectionConfig config = new AnomalyDetectionConfig();
        List<ServiceAnomalyGroupResponse> groups = new ArrayList<>(groupedCosts.size());
        boolean anyEvaluated = false;
        int totalAnomalies = 0;

        for (Map.Entry<ServiceCurrencyKey, List<DailyCostObservation>> entry : groupedCosts.entrySet()) {
            ServiceCurrencyKey key = entry.getKey();
            List<DailyCostObservation> observations = entry.getValue();

            try {
                List<AnomalyEvaluation> evaluations = anomalyDetectionService.analyze(observations, config);
                boolean groupEvaluated = evaluations.stream()
                        .anyMatch(e -> e.status() == DetectionStatus.EVALUATED);
                int groupAnomalies = (int) evaluations.stream()
                        .filter(AnomalyEvaluation::isAnomaly)
                        .count();

                if (groupEvaluated) {
                    anyEvaluated = true;
                }
                totalAnomalies += groupAnomalies;

                DetectionStatus groupStatus = groupEvaluated
                        ? DetectionStatus.EVALUATED
                        : DetectionStatus.INSUFFICIENT_DATA;

                String groupMsg = groupEvaluated
                        ? String.format("Evaluated %d observation(s); detected %d anomaly(s).", observations.size(), groupAnomalies)
                        : String.format("Insufficient baseline data across %d observation(s); minimum %d required.",
                        observations.size(), config.minimumObservations());

                groups.add(new ServiceAnomalyGroupResponse(
                        key.service(),
                        key.currency(),
                        observations.size(),
                        groupStatus,
                        groupAnomalies,
                        evaluations,
                        groupMsg
                ));
            } catch (IllegalArgumentException ex) {
                // E.g. duplicate calendar dates in persisted records: do not silently merge
                groups.add(new ServiceAnomalyGroupResponse(
                        key.service(),
                        key.currency(),
                        observations.size(),
                        DetectionStatus.INSUFFICIENT_DATA,
                        0,
                        List.of(),
                        "Could not evaluate group: " + ex.getMessage()
                ));
            }
        }

        DetectionStatus overallStatus = anyEvaluated
                ? DetectionStatus.EVALUATED
                : DetectionStatus.INSUFFICIENT_DATA;

        String summaryMsg = anyEvaluated
                ? String.format("Analyzed %d service/currency group(s); %d total anomaly(s) detected.",
                groups.size(), totalAnomalies)
                : "Historical cost baseline is insufficient across all service groups to evaluate anomalies.";

        return new AnomalyOverviewResponse(
                connection.getId(),
                connection.getAccountId(),
                analyzedAt,
                overallStatus,
                totalAnomalies,
                availability,
                groups,
                summaryMsg
        );
    }

    private ForecastOverviewResponse runForecasting(
            AwsConnection connection,
            Instant analyzedAt,
            DataAvailabilitySummary availability,
            Map<ServiceCurrencyKey, List<DailyCostObservation>> groupedCosts,
            ForecastMethod method,
            int horizonDays) {

        ForecastConfig config;
        try {
            config = new ForecastConfig(horizonDays);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }

        if (groupedCosts.isEmpty()) {
            return new ForecastOverviewResponse(
                    connection.getId(),
                    connection.getAccountId(),
                    analyzedAt,
                    ForecastStatus.INSUFFICIENT_DATA,
                    method,
                    horizonDays,
                    availability,
                    List.of(),
                    "No persisted cost records found for this connection. Sync Cost Explorer data first."
            );
        }

        List<ServiceForecastGroupResponse> groups = new ArrayList<>(groupedCosts.size());
        boolean anyForecasted = false;

        for (Map.Entry<ServiceCurrencyKey, List<DailyCostObservation>> entry : groupedCosts.entrySet()) {
            ServiceCurrencyKey key = entry.getKey();
            List<DailyCostObservation> observations = entry.getValue();

            ForecastResult result;
            try {
                result = costForecastingService.forecast(observations, method, config);
            } catch (IllegalArgumentException ex) {
                result = ForecastResult.insufficientData(
                        method, key.currency(), "Could not forecast group: " + ex.getMessage());
            }

            if (result.status() == ForecastStatus.FORECASTED) {
                anyForecasted = true;
            }

            groups.add(new ServiceForecastGroupResponse(
                    key.service(),
                    key.currency(),
                    observations.size(),
                    result
            ));
        }

        ForecastStatus overallStatus = anyForecasted
                ? ForecastStatus.FORECASTED
                : ForecastStatus.INSUFFICIENT_DATA;

        String summaryMsg = anyForecasted
                ? String.format("Generated %s forecasts (horizon=%d days) for eligible service groups.", method, horizonDays)
                : String.format("Insufficient or non-contiguous cost history for %s forecasting across all service groups.", method);

        return new ForecastOverviewResponse(
                connection.getId(),
                connection.getAccountId(),
                analyzedAt,
                overallStatus,
                method,
                horizonDays,
                availability,
                groups,
                summaryMsg
        );
    }

    private RecommendationsOverviewResponse runOptimization(
            AwsConnection connection,
            Instant analyzedAt,
            DataAvailabilitySummary availability,
            List<AwsResource> resources,
            List<AwsMetricRecord> metricRecords,
            List<AwsCostRecord> costRecords,
            AnomalyOverviewResponse anomalyResponse) {

        boolean hasAnyInput = !resources.isEmpty()
                || !metricRecords.isEmpty()
                || anomalyResponse.totalAnomalies() > 0;

        if (!hasAnyInput && costRecords.isEmpty()) {
            return new RecommendationsOverviewResponse(
                    connection.getId(),
                    connection.getAccountId(),
                    analyzedAt,
                    "INSUFFICIENT_DATA",
                    availability,
                    List.of(),
                    "No persisted resources, CloudWatch metrics, or cost records found for this connection."
            );
        }

        Map<String, List<AnomalyEvaluation>> anomaliesByService = new HashMap<>();
        for (ServiceAnomalyGroupResponse group : anomalyResponse.serviceGroups()) {
            anomaliesByService
                    .computeIfAbsent(group.service(), k -> new ArrayList<>())
                    .addAll(group.evaluations());
        }

        // OptimizationService enforces single currency across costRecords; if multiple currencies exist,
        // pass an empty cost list rather than failing resource/metric optimization.
        List<AwsCostRecord> safeCostRecords = hasSingleCurrency(costRecords) ? costRecords : List.of();

        List<OptimizationRecommendation> recommendations = optimizationService.generateRecommendations(
                resources,
                metricRecords,
                safeCostRecords,
                anomaliesByService
        );

        String message = recommendations.isEmpty()
                ? "Evaluation completed on available data; no optimization findings triggered."
                : String.format("Generated %d evidence-based optimization recommendation(s).", recommendations.size());

        return new RecommendationsOverviewResponse(
                connection.getId(),
                connection.getAccountId(),
                analyzedAt,
                "EVALUATED",
                availability,
                recommendations,
                message
        );
    }

    private static boolean hasSingleCurrency(List<AwsCostRecord> costRecords) {
        String seen = null;
        for (AwsCostRecord r : costRecords) {
            if (r == null || r.getCurrency() == null || r.getCurrency().isBlank()) {
                continue;
            }
            String curr = r.getCurrency().trim().toUpperCase(Locale.ROOT);
            if (seen == null) {
                seen = curr;
            } else if (!seen.equals(curr)) {
                return false;
            }
        }
        return true;
    }

    private DataAvailabilitySummary buildAvailability(
            List<AwsCostRecord> costRecords,
            int distinctServiceGroups,
            List<AwsResource> resources,
            List<AwsMetricRecord> metricRecords) {

        boolean hasCost = !costRecords.isEmpty();
        boolean hasResources = !resources.isEmpty();
        boolean hasMetrics = !metricRecords.isEmpty();

        String msg = String.format(
                "Persisted data: %d cost record(s) across %d service/currency group(s), %d resource(s), %d metric datapoint(s).",
                costRecords.size(), distinctServiceGroups, resources.size(), metricRecords.size()
        );

        return new DataAvailabilitySummary(
                hasCost,
                costRecords.size(),
                distinctServiceGroups,
                hasResources,
                resources.size(),
                hasMetrics,
                metricRecords.size(),
                msg
        );
    }

    private record ServiceCurrencyKey(String service, String currency) {
    }
}
