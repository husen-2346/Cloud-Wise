package cloudwise_backend.analytics.anomaly;

import java.math.BigDecimal;
import java.time.LocalDate;

public record AnomalyDetectionResult(
        LocalDate date,
        BigDecimal actualCost,
        BigDecimal historicalMedian,
        BigDecimal mad,
        Double modifiedZScore,
        boolean anomaly,
        String severity,
        String currency,
        String message
) {
}
