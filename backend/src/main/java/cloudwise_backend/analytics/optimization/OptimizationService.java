package cloudwise_backend.analytics.optimization;

import cloudwise_backend.analytics.anomaly.AnomalyDetectionResult;
import cloudwise_backend.analytics.anomaly.AnomalyEvaluation;
import cloudwise_backend.analytics.anomaly.DetectionStatus;
import cloudwise_backend.aws.entity.AwsCostRecord;
import cloudwise_backend.aws.entity.AwsMetricRecord;
import cloudwise_backend.aws.entity.AwsResource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Evidence-based optimization recommendation engine.
 * <p>
 * Analyzes persisted {@link AwsResource}, {@link AwsMetricRecord}, {@link AwsCostRecord},
 * and {@link AnomalyEvaluation} data without making live AWS or AI calls.
 * <p>
 * Design guarantees:
 * <ul>
 *   <li>Never invents savings amounts when unit pricing and resource-level billing are unavailable.</li>
 *   <li>Requires minimum observation count and time coverage before flagging low CPU utilization.</li>
 *   <li>Treats low CPU, stopped instances, and cost anomalies as investigation signals, not proof of waste.</li>
 * </ul>
 */
public class OptimizationService {

    public static final int DEFAULT_MIN_CPU_OBSERVATIONS = 12;
    public static final long DEFAULT_MIN_CPU_COVERAGE_HOURS = 24;
    public static final double DEFAULT_LOW_CPU_THRESHOLD_PERCENT = 10.0;

    private final int minCpuObservations;
    private final long minCpuCoverageHours;
    private final double lowCpuThresholdPercent;

    public OptimizationService() {
        this(DEFAULT_MIN_CPU_OBSERVATIONS, DEFAULT_MIN_CPU_COVERAGE_HOURS, DEFAULT_LOW_CPU_THRESHOLD_PERCENT);
    }

    public OptimizationService(
            int minCpuObservations,
            long minCpuCoverageHours,
            double lowCpuThresholdPercent) {
        if (minCpuObservations <= 0) {
            throw new IllegalArgumentException("Minimum CPU observations must be positive");
        }
        if (minCpuCoverageHours <= 0) {
            throw new IllegalArgumentException("Minimum CPU coverage hours must be positive");
        }
        if (!Double.isFinite(lowCpuThresholdPercent) || lowCpuThresholdPercent <= 0.0 || lowCpuThresholdPercent >= 100.0) {
            throw new IllegalArgumentException("Low CPU threshold must be finite and in (0, 100)");
        }
        this.minCpuObservations = minCpuObservations;
        this.minCpuCoverageHours = minCpuCoverageHours;
        this.lowCpuThresholdPercent = lowCpuThresholdPercent;
    }

    /**
     * Generates evidence-based optimization recommendations from persisted inventory, metrics,
     * cost records, and service-level anomaly evaluations.
     */
    public List<OptimizationRecommendation> generateRecommendations(
            List<AwsResource> resources,
            List<AwsMetricRecord> metricRecords,
            List<AwsCostRecord> costRecords,
            Map<String, List<AnomalyEvaluation>> anomaliesByService) {

        if (resources == null) {
            throw new IllegalArgumentException("Resources list cannot be null");
        }
        if (metricRecords == null) {
            throw new IllegalArgumentException("Metric records list cannot be null");
        }
        if (costRecords == null) {
            throw new IllegalArgumentException("Cost records list cannot be null");
        }
        if (anomaliesByService == null) {
            throw new IllegalArgumentException("Anomalies map cannot be null");
        }

        validateCostCurrencyConsistency(costRecords);

        List<OptimizationRecommendation> recommendations = new ArrayList<>();

        Map<String, List<AwsMetricRecord>> cpuMetricsByResource = groupValidCpuMetrics(metricRecords);

        for (AwsResource resource : resources) {
            if (resource == null) {
                continue;
            }
            String type = normalize(resource.getResourceType());
            String state = normalize(resource.getState());

            if ("ec2".equals(type)) {
                if ("running".equals(state)) {
                    evaluateRunningEc2(resource, cpuMetricsByResource.get(resource.getResourceId()))
                            .ifPresent(recommendations::add);
                } else if ("stopped".equals(state)) {
                    recommendations.add(buildStoppedEc2Recommendation(resource));
                }
            } else if ("ebs".equals(type)) {
                if ("available".equals(state)) {
                    recommendations.add(buildUnattachedEbsRecommendation(resource));
                }
            }
        }

        evaluateCostAnomalies(anomaliesByService, recommendations);

        return List.copyOf(recommendations);
    }

    private Optional<OptimizationRecommendation> evaluateRunningEc2(
            AwsResource instance,
            List<AwsMetricRecord> cpuRecords) {

        if (cpuRecords == null || cpuRecords.size() < minCpuObservations) {
            return Optional.empty();
        }

        Instant minTime = null;
        Instant maxTime = null;
        double sum = 0.0;
        double maxVal = Double.NEGATIVE_INFINITY;

        for (AwsMetricRecord record : cpuRecords) {
            Instant ts = record.getTimestamp();
            Double val = record.getValue();
            if (minTime == null || ts.isBefore(minTime)) {
                minTime = ts;
            }
            if (maxTime == null || ts.isAfter(maxTime)) {
                maxTime = ts;
            }
            sum += val;
            if (val > maxVal) {
                maxVal = val;
            }
        }

        long coverageHours = Duration.between(minTime, maxTime).toHours();
        if (coverageHours < minCpuCoverageHours) {
            return Optional.empty();
        }

        double avgCpu = sum / cpuRecords.size();
        if (avgCpu >= lowCpuThresholdPercent) {
            return Optional.empty();
        }

        RecommendationPriority priority = (avgCpu < 5.0 && maxVal < 20.0)
                ? RecommendationPriority.MEDIUM
                : RecommendationPriority.LOW;

        String resourceLabel = formatResourceLabel(instance);
        String evidence = String.format(
                "Average CPUUtilization: %.2f%% (max: %.2f%%) across %d AVERAGE datapoints spanning %d hours (%s to %s) in region %s.",
                avgCpu, maxVal, cpuRecords.size(), coverageHours, minTime, maxTime, safeValue(instance.getRegion(), "unknown")
        );

        return Optional.of(new OptimizationRecommendation(
                instance.getResourceId(),
                "AmazonEC2",
                RecommendationCategory.UNDERUTILIZED_COMPUTE,
                "Investigate potentially underutilized EC2 instance",
                String.format(
                        "Running EC2 instance %s shows sustained low CPU utilization (%.2f%% average). "
                                + "Low CPU is an investigation signal and does not by itself prove the instance is unnecessary, "
                                + "as memory, network, or periodic batch workloads are not measured here.",
                        resourceLabel, avgCpu
                ),
                "Sustained low CPU utilization over the observed monitoring window.",
                evidence,
                RecommendationConfidence.INVESTIGATION_REQUIRED,
                priority,
                null,
                null,
                "Review memory, network, and application workload patterns before considering rightsizing or scheduling."
        ));
    }

    private OptimizationRecommendation buildStoppedEc2Recommendation(AwsResource instance) {
        String resourceLabel = formatResourceLabel(instance);
        String evidence = String.format(
                "EC2 instance %s is in state 'stopped' in region %s (AZ: %s). "
                        + "Instance-to-volume attachment mapping and pricing rates are not stored in inventory.",
                resourceLabel,
                safeValue(instance.getRegion(), "unknown"),
                safeValue(instance.getAvailabilityZone(), "unknown")
        );

        return new OptimizationRecommendation(
                instance.getResourceId(),
                "AmazonEC2",
                RecommendationCategory.STOPPED_INSTANCE_STORAGE,
                "Review stopped EC2 instance for ongoing storage costs",
                String.format(
                        "EC2 instance %s is currently stopped. While EC2 compute charges generally stop for stopped instances, "
                                + "attached EBS volumes and Elastic IPs can continue to incur storage and allocation charges.",
                        resourceLabel
                ),
                "Stopped instances do not eliminate attached EBS storage charges.",
                evidence,
                RecommendationConfidence.INVESTIGATION_REQUIRED,
                RecommendationPriority.LOW,
                null,
                null,
                "Verify whether the instance is needed for standby recovery; if no longer required, snapshot any important volumes before terminating."
        );
    }

    private OptimizationRecommendation buildUnattachedEbsRecommendation(AwsResource volume) {
        String resourceLabel = formatResourceLabel(volume);
        String evidence = String.format(
                "EBS volume %s has state 'available' (unattached) in region %s (AZ: %s). "
                        + "Volume size, volume type, and unit pricing are not stored in persisted inventory.",
                resourceLabel,
                safeValue(volume.getRegion(), "unknown"),
                safeValue(volume.getAvailabilityZone(), "unknown")
        );

        return new OptimizationRecommendation(
                volume.getResourceId(),
                "AmazonEBS",
                RecommendationCategory.UNATTACHED_STORAGE,
                "Investigate unattached EBS volume",
                String.format(
                        "EBS volume %s is in 'available' state and is not currently attached to any EC2 instance. "
                                + "Unattached volumes continue to incur storage charges, though they may still hold backups or data needed for recovery.",
                        resourceLabel
                ),
                "Volume is confirmed unattached ('available') and may represent unused storage spend.",
                evidence,
                RecommendationConfidence.VERIFIED,
                RecommendationPriority.MEDIUM,
                null,
                null,
                "Confirm with the workload owner whether the data is still needed; create a snapshot if required before deleting the volume."
        );
    }

    private void evaluateCostAnomalies(
            Map<String, List<AnomalyEvaluation>> anomaliesByService,
            List<OptimizationRecommendation> recommendations) {

        for (Map.Entry<String, List<AnomalyEvaluation>> entry : anomaliesByService.entrySet()) {
            String service = entry.getKey();
            List<AnomalyEvaluation> evaluations = entry.getValue();
            if (service == null || service.isBlank() || evaluations == null) {
                continue;
            }

            for (AnomalyEvaluation evaluation : evaluations) {
                if (evaluation == null
                        || evaluation.status() != DetectionStatus.EVALUATED
                        || !evaluation.isAnomaly()) {
                    continue;
                }

                AnomalyDetectionResult result = evaluation.result();
                if (result == null) {
                    continue;
                }

                RecommendationPriority priority = mapSeverityToPriority(result.severity());
                String zScoreText = result.modifiedZScore() != null
                        ? String.format("%.2f", result.modifiedZScore())
                        : "N/A (zero-MAD tolerance fallback)";

                String evidence = String.format(
                        "Date: %s, Actual Cost: %s %s, Historical Median: %s %s, MAD: %s, Modified Z-Score: %s, Severity: %s.",
                        result.date(),
                        result.actualCost(), result.currency(),
                        result.historicalMedian(), result.currency(),
                        result.mad(),
                        zScoreText,
                        result.severity()
                );

                recommendations.add(new OptimizationRecommendation(
                        null,
                        service,
                        RecommendationCategory.COST_ANOMALY_INVESTIGATION,
                        String.format("Investigate %s cost anomaly on %s", service, result.date()),
                        String.format(
                                "Daily spend for %s on %s (%s %s) deviated significantly from the historical baseline median (%s %s). "
                                        + "An anomaly is an investigation signal and does not by itself prove waste or identify its root cause.",
                                service, result.date(), result.actualCost(), result.currency(),
                                result.historicalMedian(), result.currency()
                        ),
                        result.message(),
                        evidence,
                        RecommendationConfidence.VERIFIED,
                        priority,
                        null,
                        null,
                        "Inspect AWS Cost Explorer usage breakdown, recent deployments, or billing adjustments/credits for this service and date."
                ));
            }
        }
    }

    private Map<String, List<AwsMetricRecord>> groupValidCpuMetrics(List<AwsMetricRecord> metricRecords) {
        Map<String, List<AwsMetricRecord>> grouped = new HashMap<>();
        for (AwsMetricRecord record : metricRecords) {
            if (record == null
                    || record.getResourceId() == null || record.getResourceId().isBlank()
                    || record.getValue() == null || !Double.isFinite(record.getValue())
                    || record.getTimestamp() == null) {
                continue;
            }
            if (!"CPUUtilization".equalsIgnoreCase(record.getMetricName())) {
                continue;
            }
            if (!"AVERAGE".equalsIgnoreCase(record.getStatistic())) {
                continue;
            }
            grouped.computeIfAbsent(record.getResourceId(), k -> new ArrayList<>()).add(record);
        }
        return grouped;
    }

    private void validateCostCurrencyConsistency(List<AwsCostRecord> costRecords) {
        String expectedCurrency = null;
        for (AwsCostRecord record : costRecords) {
            if (record == null || record.getCurrency() == null || record.getCurrency().isBlank()) {
                continue;
            }
            String currency = record.getCurrency().trim();
            Currency.getInstance(currency);
            if (expectedCurrency == null) {
                expectedCurrency = currency;
            } else if (!expectedCurrency.equals(currency)) {
                throw new IllegalArgumentException(String.format(
                        "Mixed currencies detected in cost records: expected %s but found %s.",
                        expectedCurrency, currency
                ));
            }
        }
    }

    private static RecommendationPriority mapSeverityToPriority(String severity) {
        if ("HIGH".equalsIgnoreCase(severity)) {
            return RecommendationPriority.HIGH;
        }
        if ("MEDIUM".equalsIgnoreCase(severity)) {
            return RecommendationPriority.MEDIUM;
        }
        return RecommendationPriority.LOW;
    }

    private static String formatResourceLabel(AwsResource resource) {
        String name = resource.getResourceName();
        if (name != null && !name.isBlank() && !name.equals(resource.getResourceId())) {
            return resource.getResourceId() + " (" + name + ")";
        }
        return safeValue(resource.getResourceId(), "unknown-resource");
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static String safeValue(String s, String fallback) {
        return (s == null || s.isBlank()) ? fallback : s;
    }
}
