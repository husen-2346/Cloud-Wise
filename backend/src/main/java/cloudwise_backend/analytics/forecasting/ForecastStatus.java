package cloudwise_backend.analytics.forecasting;

/**
 * Outcome status of a cost forecasting request.
 */
public enum ForecastStatus {
    /**
     * Sufficient historical observations were available and a forecast was produced.
     */
    FORECASTED,

    /**
     * Historical observations were too short or had missing dates required by the method.
     * No predictions were fabricated.
     */
    INSUFFICIENT_DATA
}
