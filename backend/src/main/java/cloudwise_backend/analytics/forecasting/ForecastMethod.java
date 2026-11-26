package cloudwise_backend.analytics.forecasting;

/**
 * Supported deterministic time-series cost forecasting algorithms.
 */
public enum ForecastMethod {
    /**
     * Predicts each future day using the observed cost from the corresponding day
     * in the most recent complete seasonal cycle (7-day weekly seasonality).
     */
    SEASONAL_NAIVE,

    /**
     * Triple exponential smoothing with additive level, trend, and 7-day seasonal components.
     */
    HOLT_WINTERS_ADDITIVE
}
