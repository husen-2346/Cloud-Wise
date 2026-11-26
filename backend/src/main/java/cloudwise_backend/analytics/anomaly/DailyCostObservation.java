
package cloudwise_backend.analytics.anomaly;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DailyCostObservation(
        LocalDate date,
        BigDecimal amount,
        String currency
) {
    public DailyCostObservation {
        if (date == null) {
            throw new IllegalArgumentException("Date cannot be null");
        }

        if (amount == null) {
            throw new IllegalArgumentException("Amount cannot be null");
        }

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("Currency cannot be empty");
        }
    }
}
