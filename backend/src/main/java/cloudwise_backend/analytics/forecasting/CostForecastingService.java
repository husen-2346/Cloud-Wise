package cloudwise_backend.analytics.forecasting;

import cloudwise_backend.analytics.anomaly.DailyCostObservation;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Deterministic time-series cost forecasting engine.
 * <p>
 * Supports:
 * <ul>
 *   <li>{@link ForecastMethod#SEASONAL_NAIVE}: 7-day weekly seasonal naive forecasting.</li>
 *   <li>{@link ForecastMethod#HOLT_WINTERS_ADDITIVE}: Triple exponential smoothing with
 *       additive level, trend, and 7-day seasonal components.</li>
 * </ul>
 * <p>
 * Note on Data Isolation: {@link DailyCostObservation} contains {@code (date, amount, currency)}
 * without account or service identifiers. Callers must partition observations by
 * {@code (connectionId, service, currency)} prior to invoking this service.
 */
public class CostForecastingService {

    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal TWO = new BigDecimal("2");

    /**
     * Generates a cost forecast using the default {@link ForecastConfig}.
     *
     * @param observations historical daily cost observations for a single account, service, and currency
     * @param method       forecasting algorithm to apply
     * @return immutable {@link ForecastResult}
     */
    public ForecastResult forecast(List<DailyCostObservation> observations, ForecastMethod method) {
        return forecast(observations, method, new ForecastConfig());
    }

    /**
     * Generates a cost forecast using the provided {@link ForecastConfig}.
     *
     * @param observations historical daily cost observations for a single account, service, and currency
     * @param method       forecasting algorithm to apply
     * @param config       forecasting configuration parameters
     * @return immutable {@link ForecastResult}
     */
    public ForecastResult forecast(
            List<DailyCostObservation> observations,
            ForecastMethod method,
            ForecastConfig config) {

        if (observations == null) {
            throw new IllegalArgumentException("Observations list cannot be null.");
        }
        if (method == null) {
            throw new IllegalArgumentException("Forecast method cannot be null.");
        }
        if (config == null) {
            throw new IllegalArgumentException("Forecast configuration cannot be null.");
        }

        if (observations.isEmpty()) {
            int required = requiredMinimumObservations(method, config.seasonalPeriod());
            return ForecastResult.insufficientData(
                    method,
                    null,
                    String.format("Insufficient historical observations for %s: found 0, minimum required is %d.",
                            method, required)
            );
        }

        String currency = validateObservationsAndExtractCurrency(observations);

        List<DailyCostObservation> sorted = observations.stream()
                .sorted(Comparator.comparing(DailyCostObservation::date))
                .toList();

        return switch (method) {
            case SEASONAL_NAIVE -> forecastSeasonalNaive(sorted, currency, config);
            case HOLT_WINTERS_ADDITIVE -> forecastHoltWintersAdditive(sorted, currency, config);
        };
    }

    private ForecastResult forecastSeasonalNaive(
            List<DailyCostObservation> sorted,
            String currency,
            ForecastConfig config) {

        int period = config.seasonalPeriod();
        if (sorted.size() < period) {
            return ForecastResult.insufficientData(
                    ForecastMethod.SEASONAL_NAIVE,
                    currency,
                    String.format("Insufficient historical observations for SEASONAL_NAIVE: found %d, minimum required is %d.",
                            sorted.size(), period)
            );
        }

        Map<LocalDate, BigDecimal> byDate = new HashMap<>(sorted.size());
        for (DailyCostObservation obs : sorted) {
            byDate.put(obs.date(), obs.amount());
        }

        LocalDate lastDate = sorted.get(sorted.size() - 1).date();
        LocalDate cycleStart = lastDate.minusDays(period - 1L);

        List<LocalDate> missingDates = new ArrayList<>();
        for (int i = 0; i < period; i++) {
            LocalDate d = cycleStart.plusDays(i);
            if (!byDate.containsKey(d)) {
                missingDates.add(d);
            }
        }

        if (!missingDates.isEmpty()) {
            return ForecastResult.insufficientData(
                    ForecastMethod.SEASONAL_NAIVE,
                    currency,
                    String.format("Cannot generate SEASONAL_NAIVE forecast: %d missing calendar date(s) in the latest %d-day seasonal cycle (%s to %s), first missing: %s.",
                            missingDates.size(), period, cycleStart, lastDate, missingDates.get(0))
            );
        }

        List<ForecastPoint> points = new ArrayList<>(config.horizonDays());
        for (int h = 1; h <= config.horizonDays(); h++) {
            LocalDate forecastDate = lastDate.plusDays(h);
            int offsetInCycle = (h - 1) % period;
            LocalDate sourceDate = cycleStart.plusDays(offsetInCycle);
            BigDecimal predicted = byDate.get(sourceDate);
            points.add(new ForecastPoint(forecastDate, predicted, currency));
        }

        String msg = String.format(
                "Generated %d-day SEASONAL_NAIVE forecast (period=%d) from %s to %s using cycle %s..%s.",
                config.horizonDays(), period,
                lastDate.plusDays(1), lastDate.plusDays(config.horizonDays()),
                cycleStart, lastDate
        );
        return ForecastResult.forecasted(ForecastMethod.SEASONAL_NAIVE, currency, points, msg);
    }

    private ForecastResult forecastHoltWintersAdditive(
            List<DailyCostObservation> sorted,
            String currency,
            ForecastConfig config) {

        int period = config.seasonalPeriod();
        int required = 2 * period;
        int n = sorted.size();

        if (n < required) {
            return ForecastResult.insufficientData(
                    ForecastMethod.HOLT_WINTERS_ADDITIVE,
                    currency,
                    String.format("Insufficient historical observations for HOLT_WINTERS_ADDITIVE: found %d, minimum required is %d (2 complete %d-day cycles).",
                            n, required, period)
            );
        }

        LocalDate firstDate = sorted.get(0).date();
        LocalDate lastDate = sorted.get(n - 1).date();
        long expectedDays = ChronoUnit.DAYS.between(firstDate, lastDate) + 1;
        if (expectedDays != n) {
            return ForecastResult.insufficientData(
                    ForecastMethod.HOLT_WINTERS_ADDITIVE,
                    currency,
                    String.format("Cannot generate HOLT_WINTERS_ADDITIVE forecast: series from %s to %s has %d calendar days but only %d observations (missing dates are not zero-filled).",
                            firstDate, lastDate, expectedDays, n)
            );
        }

        BigDecimal[] y = new BigDecimal[n];
        for (int i = 0; i < n; i++) {
            y[i] = sorted.get(i).amount();
        }

        BigDecimal mBd = BigDecimal.valueOf(period);

        // Cycle 1 and Cycle 2 averages for bias-free linear initialization
        BigDecimal sum1 = BigDecimal.ZERO;
        BigDecimal sum2 = BigDecimal.ZERO;
        for (int i = 0; i < period; i++) {
            sum1 = sum1.add(y[i]);
            sum2 = sum2.add(y[i + period]);
        }
        BigDecimal mean1 = sum1.divide(mBd, MC);
        BigDecimal mean2 = sum2.divide(mBd, MC);

        // Initial trend: average slope across the two initial seasonal cycles
        BigDecimal trend = mean2.subtract(mean1).divide(mBd, MC);

        // Anchor level at t = -1 so that L_0 = mean1 - ((m - 1)/2) * trend
        BigDecimal halfMPlus1 = BigDecimal.valueOf(period + 1L).divide(TWO, MC);
        BigDecimal halfMMinus1 = BigDecimal.valueOf(period - 1L).divide(TWO, MC);
        BigDecimal level = mean1.subtract(halfMPlus1.multiply(trend, MC));

        // Initial additive seasonal components: S_i = y_i - (mean1 + (i - (m - 1)/2) * trend)
        BigDecimal[] seasonal = new BigDecimal[period];
        for (int i = 0; i < period; i++) {
            BigDecimal offset = BigDecimal.valueOf(i).subtract(halfMMinus1);
            BigDecimal detrendedBase = mean1.add(offset.multiply(trend, MC));
            seasonal[i] = y[i].subtract(detrendedBase);
        }

        BigDecimal alpha = BigDecimal.valueOf(config.alpha());
        BigDecimal oneMinusAlpha = BigDecimal.ONE.subtract(alpha);
        BigDecimal beta = BigDecimal.valueOf(config.beta());
        BigDecimal oneMinusBeta = BigDecimal.ONE.subtract(beta);
        BigDecimal gamma = BigDecimal.valueOf(config.gamma());
        BigDecimal oneMinusGamma = BigDecimal.ONE.subtract(gamma);

        // Recursive additive Holt-Winters smoothing
        for (int t = 0; t < n; t++) {
            int sIdx = t % period;
            BigDecimal prevLevel = level;
            BigDecimal prevTrend = trend;
            BigDecimal prevSeason = seasonal[sIdx];

            level = alpha.multiply(y[t].subtract(prevSeason), MC)
                    .add(oneMinusAlpha.multiply(prevLevel.add(prevTrend), MC));

            trend = beta.multiply(level.subtract(prevLevel), MC)
                    .add(oneMinusBeta.multiply(prevTrend, MC));

            seasonal[sIdx] = gamma.multiply(y[t].subtract(level), MC)
                    .add(oneMinusGamma.multiply(prevSeason, MC));
        }

        // Generate h-step ahead forecasts: y_hat(n-1+h) = L + h*T + S((n-1+h) mod m)
        List<ForecastPoint> points = new ArrayList<>(config.horizonDays());
        for (int h = 1; h <= config.horizonDays(); h++) {
            LocalDate forecastDate = lastDate.plusDays(h);
            int sIdx = ((n - 1) + h) % period;
            BigDecimal predicted = level
                    .add(BigDecimal.valueOf(h).multiply(trend, MC))
                    .add(seasonal[sIdx]);
            points.add(new ForecastPoint(forecastDate, predicted, currency));
        }

        String msg = String.format(
                "Generated %d-day HOLT_WINTERS_ADDITIVE forecast (period=%d, alpha=%.2f, beta=%.2f, gamma=%.2f) from %s to %s.",
                config.horizonDays(), period, config.alpha(), config.beta(), config.gamma(),
                lastDate.plusDays(1), lastDate.plusDays(config.horizonDays())
        );
        return ForecastResult.forecasted(ForecastMethod.HOLT_WINTERS_ADDITIVE, currency, points, msg);
    }

    private static int requiredMinimumObservations(ForecastMethod method, int period) {
        return switch (method) {
            case SEASONAL_NAIVE -> period;
            case HOLT_WINTERS_ADDITIVE -> 2 * period;
        };
    }

    private String validateObservationsAndExtractCurrency(List<DailyCostObservation> observations) {
        String expectedCurrency = null;
        Set<LocalDate> seenDates = new HashSet<>(observations.size());

        for (DailyCostObservation obs : observations) {
            if (obs == null) {
                throw new IllegalArgumentException("Observation element cannot be null.");
            }
            if (expectedCurrency == null) {
                expectedCurrency = obs.currency();
                validateCurrencyCode(expectedCurrency);
            } else if (!expectedCurrency.equals(obs.currency())) {
                throw new IllegalArgumentException(String.format(
                        "Mixed currencies detected: expected %s but found %s.",
                        expectedCurrency, obs.currency()
                ));
            }
            if (!seenDates.add(obs.date())) {
                throw new IllegalArgumentException("Duplicate observation date detected: " + obs.date());
            }
        }
        return expectedCurrency;
    }

    private void validateCurrencyCode(String currencyCode) {
        if (currencyCode == null || currencyCode.isBlank()) {
            throw new IllegalArgumentException("Currency code cannot be null or blank.");
        }
        try {
            Currency.getInstance(currencyCode);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid currency code: " + currencyCode, ex);
        }
    }
}
