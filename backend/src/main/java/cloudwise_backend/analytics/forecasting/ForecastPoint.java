package cloudwise_backend.analytics.forecasting;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Represents a single predicted daily cost point.
 */
public record ForecastPoint(
        LocalDate date,
        BigDecimal predictedCost,
        String currency
) {
    public ForecastPoint {
        if (date == null) {
            throw new IllegalArgumentException("Forecast date cannot be null");
        }
        if (predictedCost == null) {
            throw new IllegalArgumentException("Predicted cost cannot be null");
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency cannot be empty");
        }
    }
}
