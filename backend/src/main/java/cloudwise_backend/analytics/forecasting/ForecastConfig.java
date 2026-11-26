package cloudwise_backend.analytics.forecasting;

/**
 * Configuration parameters for time-series cost forecasting.
 */
public record ForecastConfig(
        int horizonDays,
        int seasonalPeriod,
        double alpha,
        double beta,
        double gamma
) {
    public static final int DEFAULT_HORIZON_DAYS = 7;
    public static final int DEFAULT_SEASONAL_PERIOD = 7;
    public static final double DEFAULT_ALPHA = 0.3;
    public static final double DEFAULT_BETA = 0.1;
    public static final double DEFAULT_GAMMA = 0.2;

    public ForecastConfig {
        if (horizonDays <= 0) {
            throw new IllegalArgumentException("Forecast horizon days must be positive: " + horizonDays);
        }
        if (seasonalPeriod < 2) {
            throw new IllegalArgumentException("Seasonal period must be at least 2: " + seasonalPeriod);
        }
        if (!Double.isFinite(alpha) || alpha < 0.0 || alpha > 1.0) {
            throw new IllegalArgumentException("Alpha must be finite and in [0, 1]: " + alpha);
        }
        if (!Double.isFinite(beta) || beta < 0.0 || beta > 1.0) {
            throw new IllegalArgumentException("Beta must be finite and in [0, 1]: " + beta);
        }
        if (!Double.isFinite(gamma) || gamma < 0.0 || gamma > 1.0) {
            throw new IllegalArgumentException("Gamma must be finite and in [0, 1]: " + gamma);
        }
    }

    public ForecastConfig() {
        this(DEFAULT_HORIZON_DAYS, DEFAULT_SEASONAL_PERIOD, DEFAULT_ALPHA, DEFAULT_BETA, DEFAULT_GAMMA);
    }

    public ForecastConfig(int horizonDays) {
        this(horizonDays, DEFAULT_SEASONAL_PERIOD, DEFAULT_ALPHA, DEFAULT_BETA, DEFAULT_GAMMA);
    }
}
