package cloudwise_backend.analytics.anomaly;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.*;

/**
 * Service-Level Daily Cost Anomaly Detection Engine.
 * <p>
 * Implements a non-parametric statistical anomaly detection algorithm using
 * Rolling Median and Median Absolute Deviation (MAD) with Modified Z-scores.
 * <p>
 * Key Mathematical Formulations:
 * <ul>
 *   <li>Median: Middle value (or average of two middle values) of sorted observations.</li>
 *   <li>MAD = Median(|X_i - Median|)</li>
 *   <li>Modified Z-Score (M): M = 0.6745 * (ActualCost - Median) / MAD</li>
 *   <li>Anomaly Condition: |M| > configured modifiedZScoreThreshold (default 3.5)</li>
 *   <li>Zero MAD Edge Case: Uses CurrencyTolerance and relative tolerance to avoid division by zero.
 *       In this case, Modified Z-score is set to null as variance is zero and division is undefined.</li>
 * </ul>
 * <p>
 * Note on Negative Costs: AWS Cost Explorer can record negative daily amounts due to
 * credits, refunds, or Savings Plans/Reserved Instance adjustments. The algorithm natively
 * supports negative amounts through signed BigDecimal arithmetic and absolute deviation logic.
 */
public class AnomalyDetectionService {

    /**
     * Scaling constant for normal distribution consistency (Boris Iglewicz and David Hoaglin, 1993).
     * For normal distributions, E[MAD] = 0.6745 * sigma, so multiplying by 0.6745 normalizes
     * the scale to standard normal deviation units.
     */
    private static final BigDecimal Z_SCORE_FACTOR = new BigDecimal("0.6745");
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final MathContext MC = MathContext.DECIMAL64;

    /**
     * Severity boundary multipliers relative to the configured Modified Z-score threshold (T):
     * - LOW:    T < |M| <= 1.5 * T
     * - MEDIUM: 1.5 * T < |M| <= 3.0 * T
     * - HIGH:   |M| > 3.0 * T
     */
    private static final double SEVERITY_LOW_MULTIPLIER = 1.5;
    private static final double SEVERITY_MEDIUM_MULTIPLIER = 3.0;

    /**
     * Evaluates a full chronological series of daily cost observations using default configuration.
     *
     * @param observations the daily cost observations to analyze
     * @return list of evaluations for each observation in chronological order
     */
    public List<AnomalyEvaluation> analyze(List<DailyCostObservation> observations) {
        return analyze(observations, new AnomalyDetectionConfig());
    }

    /**
     * Evaluates a full chronological series of daily cost observations.
     *
     * @param observations the daily cost observations to analyze
     * @param config       the anomaly detection algorithm configuration
     * @return list of evaluations for each observation in chronological order
     */
    public List<AnomalyEvaluation> analyze(List<DailyCostObservation> observations, AnomalyDetectionConfig config) {
        if (observations == null) {
            throw new IllegalArgumentException("Observations list cannot be null.");
        }
        if (config == null) {
            throw new IllegalArgumentException("Configuration cannot be null.");
        }
        if (observations.isEmpty()) {
            return List.of();
        }

        validateObservationsList(observations);

        // Sort defensively into a new list without mutating caller's input
        List<DailyCostObservation> sorted = observations.stream()
                .sorted(Comparator.comparing(DailyCostObservation::date))
                .toList();

        List<AnomalyEvaluation> evaluations = new ArrayList<>(sorted.size());

        for (int i = 0; i < sorted.size(); i++) {
            DailyCostObservation target = sorted.get(i);
            LocalDate windowStart = target.date().minusDays(config.baselineWindowDays());
            LocalDate windowEnd = target.date().minusDays(1);

            // Filter historical baseline strictly within [target - windowDays, target - 1]
            List<DailyCostObservation> baseline = new ArrayList<>();
            for (DailyCostObservation candidate : sorted) {
                LocalDate d = candidate.date();
                if (!d.isBefore(windowStart) && !d.isAfter(windowEnd)) {
                    baseline.add(candidate);
                }
            }

            AnomalyEvaluation evaluation = evaluateSingleObservation(target, baseline, config);
            evaluations.add(evaluation);
        }

        return Collections.unmodifiableList(evaluations);
    }

    /**
     * Evaluates a single target observation against a provided historical observation pool.
     *
     * @param target                 the observation to evaluate
     * @param historicalObservations pool of historical observations to form baseline
     * @param config                 configuration parameters
     * @return the resulting AnomalyEvaluation
     */
    public AnomalyEvaluation evaluateObservation(
            DailyCostObservation target,
            List<DailyCostObservation> historicalObservations,
            AnomalyDetectionConfig config) {

        if (target == null) {
            throw new IllegalArgumentException("Target observation cannot be null.");
        }
        if (historicalObservations == null) {
            throw new IllegalArgumentException("Historical observations cannot be null.");
        }
        if (config == null) {
            throw new IllegalArgumentException("Configuration cannot be null.");
        }

        validateCurrencyCode(target.currency());

        LocalDate windowStart = target.date().minusDays(config.baselineWindowDays());
        LocalDate windowEnd = target.date().minusDays(1);

        Set<LocalDate> seenDates = new HashSet<>();
        List<DailyCostObservation> validBaseline = new ArrayList<>();

        for (DailyCostObservation obs : historicalObservations) {
            if (obs == null) {
                throw new IllegalArgumentException("Baseline observation element cannot be null.");
            }
            if (!obs.currency().equals(target.currency())) {
                throw new IllegalArgumentException(String.format(
                        "Mixed currencies detected: target currency is %s, baseline contained %s.",
                        target.currency(), obs.currency()
                ));
            }
            LocalDate d = obs.date();
            if (!seenDates.add(d)) {
                throw new IllegalArgumentException("Duplicate baseline date detected: " + d);
            }
            if (!d.isBefore(windowStart) && !d.isAfter(windowEnd)) {
                validBaseline.add(obs);
            }
        }

        return evaluateSingleObservation(target, validBaseline, config);
    }

    /**
     * Calculates the statistical median of a list of monetary BigDecimal values.
     *
     * @param values list of BigDecimal numbers
     * @return the median value
     */
    public BigDecimal calculateMedian(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("Cannot calculate median of null or empty list.");
        }

        List<BigDecimal> sorted = values.stream()
                .sorted(BigDecimal::compareTo)
                .toList();

        int size = sorted.size();
        if (size % 2 == 1) {
            return sorted.get(size / 2);
        } else {
            BigDecimal mid1 = sorted.get((size / 2) - 1);
            BigDecimal mid2 = sorted.get(size / 2);
            return mid1.add(mid2).divide(TWO, MC);
        }
    }

    /**
     * Calculates the Median Absolute Deviation (MAD) for values given their historical median.
     * <p>
     * Formula: MAD = Median(|X_i - Median|)
     *
     * @param values list of observations
     * @param median the pre-calculated median
     * @return the Median Absolute Deviation
     */
    public BigDecimal calculateMad(List<BigDecimal> values, BigDecimal median) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("Cannot calculate MAD of null or empty list.");
        }
        if (median == null) {
            throw new IllegalArgumentException("Historical median cannot be null.");
        }

        List<BigDecimal> absoluteDeviations = new ArrayList<>(values.size());
        for (BigDecimal val : values) {
            absoluteDeviations.add(val.subtract(median).abs());
        }

        return calculateMedian(absoluteDeviations);
    }

    /**
     * Core evaluation logic executing statistical checks for a target observation against a baseline.
     */
    private AnomalyEvaluation evaluateSingleObservation(
            DailyCostObservation target,
            List<DailyCostObservation> baseline,
            AnomalyDetectionConfig config) {

        int validCount = baseline.size();
        if (validCount < config.minimumObservations()) {
            return AnomalyEvaluation.insufficientData(target.date(), validCount, config.minimumObservations());
        }

        List<BigDecimal> amounts = baseline.stream().map(DailyCostObservation::amount).toList();
        BigDecimal median = calculateMedian(amounts);
        BigDecimal mad = calculateMad(amounts, median);
        BigDecimal actualCost = target.amount();
        BigDecimal diff = actualCost.subtract(median);
        BigDecimal absDiff = diff.abs();

        boolean isAnomaly;
        Double modifiedZScore;
        String severity;
        String message;

        // Edge Case: When MAD = 0 (identical historical observations or zero variance)
        if (mad.compareTo(BigDecimal.ZERO) == 0) {
            BigDecimal absoluteTolerance = CurrencyTolerance.getAbsoluteTolerance(target.currency());
            BigDecimal relativeToleranceFactor = BigDecimal.valueOf(config.relativeTolerance());
            BigDecimal relativeThreshold = median.abs().multiply(relativeToleranceFactor, MC);
            BigDecimal finalTolerance = absoluteTolerance.max(relativeThreshold);

            // In zero-variance historical data, division by MAD (0) is undefined, so modifiedZScore is null.
            modifiedZScore = null;

            if (absDiff.compareTo(finalTolerance) > 0) {
                isAnomaly = true;
                severity = "HIGH";
                message = diff.compareTo(BigDecimal.ZERO) > 0
                        ? "Daily cost is significantly higher than the zero-variance historical baseline (zero-MAD tolerance fallback applied)."
                        : "Daily cost is significantly lower than the zero-variance historical baseline (zero-MAD tolerance fallback applied).";
            } else {
                isAnomaly = false;
                severity = "NORMAL";
                message = "Daily cost is within acceptable tolerance of the zero-variance historical baseline (zero-MAD tolerance fallback applied).";
            }
        } else {
            // General Case: MAD > 0
            BigDecimal zScoreBd = diff.multiply(Z_SCORE_FACTOR, MC).divide(mad, MC);
            modifiedZScore = zScoreBd.doubleValue();
            double absZScore = Math.abs(modifiedZScore);

            isAnomaly = absZScore > config.modifiedZScoreThreshold();

            if (!isAnomaly) {
                severity = "NORMAL";
                message = "Daily cost is within the expected historical baseline.";
            } else {
                double threshold = config.modifiedZScoreThreshold();
                if (absZScore <= SEVERITY_LOW_MULTIPLIER * threshold) {
                    severity = "LOW";
                } else if (absZScore <= SEVERITY_MEDIUM_MULTIPLIER * threshold) {
                    severity = "MEDIUM";
                } else {
                    severity = "HIGH";
                }

                if (diff.compareTo(BigDecimal.ZERO) > 0) {
                    message = "Daily cost is significantly higher than the historical baseline.";
                } else {
                    message = "Daily cost is significantly lower than the historical baseline.";
                }
            }
        }

        AnomalyDetectionResult result = new AnomalyDetectionResult(
                target.date(),
                actualCost,
                median,
                mad,
                modifiedZScore,
                isAnomaly,
                severity,
                target.currency(),
                message
        );

        return AnomalyEvaluation.evaluated(result);
    }

    /**
     * Validates structural invariants across the list of observations:
     * - No null elements
     * - Exactly one consistent currency across all records
     * - Valid ISO-4217 currency code
     * - No duplicate calendar dates
     */
    private void validateObservationsList(List<DailyCostObservation> observations) {
        String expectedCurrency = null;
        Set<LocalDate> seenDates = new HashSet<>();

        for (DailyCostObservation obs : observations) {
            if (obs == null) {
                throw new IllegalArgumentException("Observation element cannot be null.");
            }
            if (expectedCurrency == null) {
                expectedCurrency = obs.currency();
                validateCurrencyCode(expectedCurrency);
            } else if (!expectedCurrency.equals(obs.currency())) {
                throw new IllegalArgumentException(String.format(
                        "Mixed currencies detected: expected %s but found %s.",
                        expectedCurrency, obs.currency()
                ));
            }

            if (!seenDates.add(obs.date())) {
                throw new IllegalArgumentException("Duplicate observation date detected: " + obs.date());
            }
        }
    }

    /**
     * Validates that the currency string corresponds to a valid standard currency code.
     */
    private void validateCurrencyCode(String currencyCode) {
        if (currencyCode == null || currencyCode.isBlank()) {
            throw new IllegalArgumentException("Currency code cannot be null or blank.");
        }
        try {
            Currency.getInstance(currencyCode);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid currency code: " + currencyCode, ex);
        }
    }
}
