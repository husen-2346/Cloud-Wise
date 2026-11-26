package cloudwise_backend.analytics.anomaly;

public record AnomalyDetectionConfig(
        int baselineWindowDays,
        int minimumObservations,
        double modifiedZScoreThreshold,
        double relativeTolerance
) {
    public AnomalyDetectionConfig {
        if (baselineWindowDays <= 0) {
            throw new IllegalArgumentException("Baseline window days must be positive");
        }
        if (minimumObservations <= 0) {
            throw new IllegalArgumentException("Minimum observations must be positive");
        }
        if (minimumObservations > baselineWindowDays) {
            throw new IllegalArgumentException("Minimum observations cannot exceed baseline window days");
        }
        if (!Double.isFinite(modifiedZScoreThreshold) || modifiedZScoreThreshold <= 0.0) {
            throw new IllegalArgumentException("Modified Z-score threshold must be positive and finite: " + modifiedZScoreThreshold);
        }
        if (!Double.isFinite(relativeTolerance) || relativeTolerance < 0.0 || relativeTolerance >= 1.0) {
            throw new IllegalArgumentException("Relative tolerance must be finite and in the range [0, 1): " + relativeTolerance);
        }
    }

    public AnomalyDetectionConfig() {
        this(14, 7, 3.5, 0.01);
    }
}
