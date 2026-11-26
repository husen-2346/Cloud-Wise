package cloudwise_backend.analytics.forecasting;

import java.util.List;

/**
 * Immutable result of a cost forecasting evaluation.
 */
public record ForecastResult(
        ForecastStatus status,
        ForecastMethod method,
        String currency,
        List<ForecastPoint> points,
        String message
) {
    public ForecastResult {
        if (status == null) {
            throw new IllegalArgumentException("Forecast status cannot be null");
        }
        if (method == null) {
            throw new IllegalArgumentException("Forecast method cannot be null");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Forecast message cannot be blank");
        }
        points = points == null ? List.of() : List.copyOf(points);

        if (status == ForecastStatus.FORECASTED) {
            if (currency == null || currency.isBlank()) {
                throw new IllegalArgumentException("Currency cannot be blank when status is FORECASTED");
            }
            if (points.isEmpty()) {
                throw new IllegalArgumentException("Forecast points cannot be empty when status is FORECASTED");
            }
        }
    }

    public static ForecastResult forecasted(
            ForecastMethod method,
            String currency,
            List<ForecastPoint> points,
            String message) {
        return new ForecastResult(ForecastStatus.FORECASTED, method, currency, points, message);
    }

    public static ForecastResult insufficientData(
            ForecastMethod method,
            String currency,
            String message) {
        return new ForecastResult(ForecastStatus.INSUFFICIENT_DATA, method, currency, List.of(), message);
    }
}
