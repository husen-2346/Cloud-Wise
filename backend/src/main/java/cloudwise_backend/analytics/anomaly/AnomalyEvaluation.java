package cloudwise_backend.analytics.anomaly;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Represents the evaluation outcome for a single daily cost observation.
 * <p>
 * This record wraps the statistical {@link AnomalyDetectionResult} while cleanly
 * addressing the architectural need to represent insufficient historical data
 * without falsely classifying unanalyzed observations as normal.
 */
public record AnomalyEvaluation(
        LocalDate date,
        DetectionStatus status,
        AnomalyDetectionResult result,
        String message
) {
    public AnomalyEvaluation {
        if (date == null) {
            throw new IllegalArgumentException("Date cannot be null");
        }
        if (status == null) {
            throw new IllegalArgumentException("Detection status cannot be null");
        }
        if (status == DetectionStatus.EVALUATED && result == null) {
            throw new IllegalArgumentException("Result cannot be null when status is EVALUATED");
        }
    }

    /**
     * Creates an evaluated result outcome.
     *
     * @param result the statistical anomaly detection result
     * @return an AnomalyEvaluation with EVALUATED status
     */
    public static AnomalyEvaluation evaluated(AnomalyDetectionResult result) {
        if (result == null) {
            throw new IllegalArgumentException("AnomalyDetectionResult cannot be null");
        }
        return new AnomalyEvaluation(
                result.date(),
                DetectionStatus.EVALUATED,
                result,
                result.message()
        );
    }

    /**
     * Creates an insufficient data outcome.
     *
     * @param date                 the observation date being evaluated
     * @param availableObservations number of valid baseline observations found
     * @param requiredObservations  minimum required observations
     * @return an AnomalyEvaluation with INSUFFICIENT_DATA status
     */
    public static AnomalyEvaluation insufficientData(LocalDate date, int availableObservations, int requiredObservations) {
        String msg = String.format(
                "Insufficient historical baseline for %s: found %d valid observations, minimum required is %d.",
                date, availableObservations, requiredObservations
        );
        return new AnomalyEvaluation(date, DetectionStatus.INSUFFICIENT_DATA, null, msg);
    }

    /**
     * Returns an Optional containing the statistical result if evaluated.
     */
    public Optional<AnomalyDetectionResult> getResult() {
        return Optional.ofNullable(result);
    }

    /**
     * Convenient check if this evaluation represents a confirmed statistical anomaly.
     */
    public boolean isAnomaly() {
        return result != null && result.anomaly();
    }
}
