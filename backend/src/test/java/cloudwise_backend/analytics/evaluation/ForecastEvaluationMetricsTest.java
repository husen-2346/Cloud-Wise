package cloudwise_backend.analytics.evaluation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ForecastEvaluationMetricsTest {

    @Test
    @DisplayName("Computes exact MAE and RMSE for known forecast errors")
    void testMaeAndRmseCalculation() {
        List<BigDecimal> actuals = List.of(new BigDecimal("10"), new BigDecimal("20"), new BigDecimal("30"));
        List<BigDecimal> predicted = List.of(new BigDecimal("12"), new BigDecimal("18"), new BigDecimal("26"));
        // Errors: -2, +2, +4 -> |e| = 2, 2, 4 -> MAE = 8/3 = 2.6666...
        // e^2 = 4, 4, 16 -> MSE = 24/3 = 8 -> RMSE = sqrt(8) = 2.828427...
        ForecastEvaluationMetrics metrics = ForecastEvaluationMetrics.compute(actuals, predicted);

        assertEquals(3, metrics.sampleCount());
        assertTrue(metrics.mae().subtract(new BigDecimal("2.6666667")).abs().compareTo(new BigDecimal("0.001")) < 0);
        assertTrue(metrics.rmse().subtract(new BigDecimal("2.8284271")).abs().compareTo(new BigDecimal("0.001")) < 0);
    }

    @Test
    @DisplayName("Rejects mismatched, empty, or null inputs")
    void testInvalidInputs() {
        assertThrows(IllegalArgumentException.class, () -> ForecastEvaluationMetrics.compute(null, List.of()));
        assertThrows(IllegalArgumentException.class, () -> ForecastEvaluationMetrics.compute(List.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> ForecastEvaluationMetrics.compute(List.of(BigDecimal.ONE), List.of(BigDecimal.ONE, BigDecimal.TEN)));
    }
}
