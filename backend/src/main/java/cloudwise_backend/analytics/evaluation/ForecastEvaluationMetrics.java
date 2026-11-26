package cloudwise_backend.analytics.evaluation;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

/**
 * Forecast accuracy metrics (MAE and RMSE) computed from aligned actual and predicted values.
 */
public record ForecastEvaluationMetrics(
        int sampleCount,
        BigDecimal mae,
        BigDecimal rmse
) {
    private static final MathContext MC = MathContext.DECIMAL64;

    public static ForecastEvaluationMetrics compute(List<BigDecimal> actuals, List<BigDecimal> predicted) {
        if (actuals == null || predicted == null) {
            throw new IllegalArgumentException("Actuals and predicted lists cannot be null");
        }
        if (actuals.size() != predicted.size() || actuals.isEmpty()) {
            throw new IllegalArgumentException("Actuals and predicted lists must be non-empty and of equal size");
        }

        BigDecimal sumAbsError = BigDecimal.ZERO;
        BigDecimal sumSqError = BigDecimal.ZERO;
        int n = actuals.size();

        for (int i = 0; i < n; i++) {
            BigDecimal actual = actuals.get(i);
            BigDecimal pred = predicted.get(i);
            if (actual == null || pred == null) {
                throw new IllegalArgumentException("Values cannot contain null elements");
            }
            BigDecimal err = actual.subtract(pred);
            sumAbsError = sumAbsError.add(err.abs());
            sumSqError = sumSqError.add(err.multiply(err, MC));
        }

        BigDecimal count = BigDecimal.valueOf(n);
        BigDecimal mae = sumAbsError.divide(count, MC);
        BigDecimal mse = sumSqError.divide(count, MC);
        BigDecimal rmse = mse.sqrt(MC);

        return new ForecastEvaluationMetrics(n, mae, rmse);
    }
}
